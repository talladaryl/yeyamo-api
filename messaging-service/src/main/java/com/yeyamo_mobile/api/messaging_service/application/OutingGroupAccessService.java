package com.yeyamo_mobile.api.messaging_service.application;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.ConversationView;
import com.yeyamo_mobile.api.messaging_service.domain.MemberRole;
import com.yeyamo_mobile.api.messaging_service.infrastructure.client.EventParticipantsClient;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.OutingGroupLinkEntity;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.OutingGroupLinkRepository;

/**
 * Resolves the one durable outing-to-group link without exposing a group to
 * callers that are not active conversation members.
 *
 * <p>A caller who is registered for the outing but missing from the group is
 * added on the spot, by asking event-service. That repairs groups created
 * before the backfill existed, and groups whose registration message was lost,
 * without a migration: the first person to open the group fixes their own
 * membership (RAPPORT_14 §9).</p>
 */
@Service
public class OutingGroupAccessService {
    private static final Logger log = LoggerFactory.getLogger(OutingGroupAccessService.class);
    private final OutingGroupLinkRepository links;
    private final MessagingApplicationService conversations;
    private final EventParticipantsClient participants;

    public OutingGroupAccessService(OutingGroupLinkRepository links, MessagingApplicationService conversations,
            EventParticipantsClient participants) {
        this.links = links;
        this.conversations = conversations;
        this.participants = participants;
    }

    /** Not read-only any more: the reconciliation below writes a membership. */
    @Transactional
    public ConversationView resolveForMember(String actorId, UUID outingId) {
        OutingGroupLinkEntity link = links.findById(outingId).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Le groupe de cette sortie n'est pas encore disponible"));
        try {
            ConversationView group = conversations.get(actorId, link.getConversationId());
            log.info("event=OUTING_GROUP_RESOLVED outingId={} groupId={} actorId={}", outingId, group.id(), actorId);
            return group;
        } catch (RuntimeException notAMember) {
            ConversationView reconciled = reconcile(actorId, outingId, link);
            // Not entitled, or event-service could not say: the original
            // refusal stands, unchanged.
            if (reconciled == null) throw notAMember;
            return reconciled;
        }
    }

    /**
     * Adds the caller when event-service confirms they belong to the outing.
     *
     * @return the group, or {@code null} to leave the original refusal in place
     */
    private ConversationView reconcile(String actorId, UUID outingId, OutingGroupLinkEntity link) {
        if (actorId == null || actorId.isBlank()) return null;
        var roster = participants.fetch(outingId).orElse(null);
        if (roster == null) {
            log.warn("event=OUTING_GROUP_ACCESS_RECONCILE_SKIPPED outingId={} reason=participants_unavailable", outingId);
            return null;
        }
        boolean organizer = roster.isOrganizer(actorId);
        if (!organizer && !roster.isRegistered(actorId)) return null;

        MemberRole role = organizer ? MemberRole.OWNER : MemberRole.MEMBER;
        try {
            // The link's owner is the actor of the add: the caller is precisely
            // the one who has no rights on this conversation yet.
            conversations.addMemberWithRole(link.getOwnerUserId(), link.getConversationId(), actorId, role, null);
        } catch (RuntimeException failure) {
            log.warn("event=OUTING_GROUP_ACCESS_RECONCILE_FAILED outingId={} reason={}",
                    outingId, failure.getClass().getSimpleName());
            return null;
        }
        log.info("event=OUTING_GROUP_ACCESS_RECONCILED outingId={} userId={} role={}", outingId, actorId, role);
        return conversations.get(actorId, link.getConversationId());
    }
}
