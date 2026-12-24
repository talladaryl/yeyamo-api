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
import com.yeyamo_mobile.api.messaging_service.domain.MessagingException;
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
        requireAnOuting(outingId);
        try {
            ConversationView group = conversations.get(actorId, link.getConversationId());
            log.info("event=OUTING_GROUP_RESOLVED outingId={} groupId={} actorId={}", outingId, group.id(), actorId);
            return group;
        } catch (RuntimeException notAMember) {
            ConversationView reconciled = reconcileSafely(actorId, outingId, link);
            // Not entitled, or event-service could not say: the original
            // refusal stands, unchanged.
            if (reconciled == null) throw refusal(notAMember, outingId);
            return reconciled;
        }
    }

    /**
     * Un EVENEMENT n'a pas de groupe de discussion en V1 (T2-C, decision de Daryl).
     *
     * <p>Un evenement de partenaire publie avant T2-C en a recu un, parce que
     * {@code OutingGroupConsumer} ne regardait que la visibilite. Ce groupe
     * N'EST PAS supprime : il reste dans la messagerie de ses membres, qui y
     * accedent par la route normale des conversations. C'est cette route-ci,
     * {@code /messaging/outings/{id}/group}, qui cesse de le servir -- pour qu'il
     * n'existe aucun chemin ou un evenement se comporterait comme une sortie.</p>
     *
     * <p><strong>Volontairement ouvert en cas de panne.</strong> Si event-service
     * ne repond pas, le type est inconnu et l'acces N'EST PAS refuse : priver les
     * membres d'une vraie sortie de leur groupe parce qu'un service est muet
     * serait pire que de servir un groupe d'evenement une minute de trop. Le
     * refus n'est prononce que sur une reponse qui dit EVENEMENT.</p>
     */
    private void requireAnOuting(UUID outingId) {
        var roster = participants.fetch(outingId).orElse(null);
        if (roster == null) return;
        if (!roster.isTicketedEvent()) return;
        log.info("event=OUTING_GROUP_REFUSED_TICKETED_EVENT outingId={}", outingId);
        throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Cet événement n'a pas de groupe de discussion");
    }

    /**
     * La reconciliation, dont AUCUNE exception ne sort (T2-C 1.2).
     *
     * <p><strong>Le defaut corrige.</strong> {@code reconcile} etait appelee
     * depuis l'interieur du {@code catch} ci-dessus. Une exception levee la
     * n'est plus rattrapee par ce {@code catch} : elle remontait jusqu'au
     * controleur, ou aucun gestionnaire ne la connait, donc 500. C'est la cause
     * du 500 de C4 : a 13:41 et 13:44 l'appelant etait membre actif -- le
     * {@code try} reussissait et rendait 200 ; a 21:14 un appelant NON membre a
     * declenche ce chemin, et la reconciliation y a echoue.</p>
     *
     * <p>Les donnees de production l'ont confirme : la conversation 5f207cee de
     * l'activite existe, de type GROUP, avec trois membres ACTIVE -- il n'y a ni
     * lien casse ni conversation disparue. Seul ce chemin pouvait produire un
     * 500.</p>
     */
    private ConversationView reconcileSafely(String actorId, UUID outingId, OutingGroupLinkEntity link) {
        try {
            return reconcile(actorId, outingId, link);
        } catch (RuntimeException failure) {
            // Jamais le message : il peut porter un identifiant de compte.
            log.warn("event=OUTING_GROUP_ACCESS_RECONCILE_ERROR outingId={} reason={}",
                    outingId, failure.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Le refus rendu a l'appelant, toujours mappe en statut HTTP (T2-C 1.2).
     *
     * <p>Un refus de messagerie -- non membre, conversation introuvable -- est
     * relance tel quel : le gestionnaire le rend en 403 ou en 404, et le mobile
     * sait le dire. Tout autre echec, une panne de base par exemple, n'est NI un
     * refus de droit NI une absence : il devient 503, pour ne pas faire passer
     * une panne pour une interdiction. Sa cause reelle reste dans le journal
     * ci-dessous, donc elle n'est pas masquee.</p>
     */
    private RuntimeException refusal(RuntimeException original, UUID outingId) {
        if (original instanceof MessagingException) return original;
        log.error("event=OUTING_GROUP_ACCESS_FAILED outingId={} reason={}",
                outingId, original.getClass().getSimpleName());
        return new MessagingException("GROUP_UNAVAILABLE",
                "Le groupe de cette sortie est momentanément indisponible.");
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
