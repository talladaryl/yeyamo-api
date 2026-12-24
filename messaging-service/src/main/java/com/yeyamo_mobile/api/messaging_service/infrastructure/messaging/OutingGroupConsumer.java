package com.yeyamo_mobile.api.messaging_service.infrastructure.messaging;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.messaging_service.application.MessagingApplicationService;
import com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.CreateConversation;
import com.yeyamo_mobile.api.messaging_service.application.port.MessagingEventPort;
import com.yeyamo_mobile.api.messaging_service.domain.ConversationType;
import com.yeyamo_mobile.api.messaging_service.infrastructure.client.EventParticipantsClient;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.OutingGroupLinkEntity;
import com.yeyamo_mobile.api.messaging_service.infrastructure.persistence.OutingGroupLinkRepository;

/** Creates exactly one owner-only group when a public outing is published. */
@Component
public class OutingGroupConsumer {
    private static final Logger log = LoggerFactory.getLogger(OutingGroupConsumer.class);
    private final ObjectMapper mapper;
    private final MessagingApplicationService conversations;
    private final OutingGroupLinkRepository links;
    private final MessagingEventPort events;
    private final EventParticipantsClient participants;

    public OutingGroupConsumer(ObjectMapper mapper, MessagingApplicationService conversations,
            OutingGroupLinkRepository links, MessagingEventPort events, EventParticipantsClient participants) {
        this.mapper = mapper;
        this.conversations = conversations;
        this.links = links;
        this.events = events;
        this.participants = participants;
    }

    @KafkaListener(topics = "${yeyamo.kafka.topics.event-events:event.events}",
            groupId = "${spring.kafka.consumer.group-id:messaging-service}-outing-groups")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        if (!"event-service".equals(text(event, "producer"))) return;
        String eventType = text(event, "eventType");
        if ("event.registration.created".equals(eventType)) {
            addRegisteredParticipant(event);
            return;
        }
        if ("event.registration.cancelled".equals(eventType)) {
            removeCancelledParticipant(event);
            return;
        }
        if (!"event.published".equals(eventType)) return;
        JsonNode payload = event.path("payload");
        if (!"PUBLIC".equals(text(payload, "visibility"))) return;
        if (!deservesAGroup(payload, event)) return;

        UUID outingId = UUID.fromString(required(payload, "eventId"));
        String ownerId = required(payload, "organizerUserId");
        String title = required(payload, "title");
        String correlationId = text(event, "correlationId");

        OutingGroupLinkEntity existing = links.findById(outingId).orElse(null);
        if (existing != null) {
            log.info("event=OUTING_GROUP_ALREADY_EXISTS outingId={} groupId={} correlationId={}", outingId, existing.getConversationId(), correlationId);
            return;
        }

        log.info("event=OUTING_GROUP_CREATE_START outingId={} correlationId={}", outingId, correlationId);
        var group = conversations.create(ownerId, new CreateConversation(ConversationType.GROUP, groupTitle(title), Set.of()), correlationId);
        links.save(OutingGroupLinkEntity.create(outingId, group.id(), ownerId));
        events.publish("messaging.outing.group.created", outingId.toString(), ownerId, correlationId, Set.of(ownerId),
                Map.of("outingId", outingId.toString(), "groupId", group.id().toString()), group);
        log.info("event=OUTING_GROUP_CREATED outingId={} groupId={} correlationId={}", outingId, group.id(), correlationId);
        backfillParticipants(outingId, group.id(), ownerId, correlationId);
    }

    /**
     * Un groupe de discussion n'appartient qu'aux SORTIES (T2-C 2.1, R-c4).
     *
     * <p><strong>Le defaut corrige.</strong> Ce consommateur creait un groupe
     * pour TOUT {@code event.published} dont la visibilite est {@code PUBLIC},
     * sans jamais regarder le type de l'activite. C'est la cause de C4 :
     * l'evenement de partenaire du test 2 a recu un groupe de sortie, et le meme
     * identifiant a donc servi a la fois d'evenement -- avec sa billetterie -- et
     * de sortie -- avec son groupe. Les donnees de production l'ont confirme :
     * trois liens de groupe pour trois activites publiques, dont un evenement de
     * partenaire.</p>
     *
     * <p><strong>Ce qui n'est PAS fait.</strong> Aucun groupe existant n'est
     * supprime. Le groupe deja cree pour cet evenement reste accessible a ses
     * trois membres ; seule la creation de NOUVEAUX groupes est filtree.</p>
     *
     * <p><strong>Compatibilite.</strong> Un message anterieur a T2-C ne porte pas
     * {@code activityKind}. Dans ce cas le comportement d'avant est conserve --
     * le groupe est cree -- pour qu'un rejeu de Kafka ne prive aucune sortie
     * existante de son groupe. Un rejeu pour une activite qui en a deja un est de
     * toute facon court-circuite par {@code links.findById} juste en dessous.</p>
     */
    private boolean deservesAGroup(JsonNode payload, JsonNode event) {
        String kind = text(payload, "activityKind");
        if (kind == null || kind.isBlank()) return true;
        if ("OUTING".equals(kind)) return true;
        log.info("event=OUTING_GROUP_SKIPPED_NOT_AN_OUTING eventId={} activityKind={} correlationId={}",
                text(payload, "eventId"), kind, text(event, "correlationId"));
        return false;
    }

    /**
     * Adds everyone already registered when the group is created.
     *
     * <p>A registration that arrived before the group existed had nowhere to go
     * and was dropped. Rather than buffering those messages, the roster is read
     * back from event-service, which owns it — so the group is correct whatever
     * order Kafka delivered things in.</p>
     *
     * <p>A failure here must never fail the group creation nor the Kafka
     * message: an outing with a group and one member is recoverable (the access
     * reconciliation repairs it), an unprocessable message is not.</p>
     */
    private void backfillParticipants(UUID outingId, UUID groupId, String ownerId, String correlationId) {
        var roster = participants.fetch(outingId).orElse(null);
        if (roster == null) {
            log.warn("event=OUTING_GROUP_BACKFILL_SKIPPED outingId={} reason=participants_unavailable correlationId={}",
                    outingId, correlationId);
            return;
        }
        int added = 0;
        for (String participantId : roster.participantUserIds()) {
            // The organizer is already a member, with the OWNER role.
            if (participantId == null || participantId.isBlank() || participantId.equals(ownerId)) continue;
            try {
                conversations.addMember(ownerId, groupId, participantId, correlationId);
                added++;
            } catch (RuntimeException failure) {
                // One participant that cannot be added must not strand the rest.
                log.warn("event=OUTING_GROUP_BACKFILL_MEMBER_FAILED outingId={} reason={}",
                        outingId, failure.getClass().getSimpleName());
            }
        }
        log.info("event=OUTING_GROUP_BACKFILL outingId={} added={} correlationId={}", outingId, added, correlationId);
    }

    /** Event-service is the source of truth for registrations. Replaying the
     * event is safe because addMember returns the existing active membership. */
    private void addRegisteredParticipant(JsonNode event) {
        JsonNode payload = event.path("payload");
        UUID outingId = UUID.fromString(required(payload, "eventId"));
        String participantId = required(payload, "registrationUserId");
        String correlationId = text(event, "correlationId");
        OutingGroupLinkEntity link = links.findById(outingId).orElse(null);
        if (link == null) {
            // Not deferred — nothing retries this message. The registration is
            // recovered by the backfill when the group is created.
            log.info("event=OUTING_GROUP_PARTICIPANT_PENDING outingId={} participantId={} correlationId={}", outingId, participantId, correlationId);
            return;
        }
        if (participantId.equals(link.getOwnerUserId())) return;
        conversations.addMember(link.getOwnerUserId(), link.getConversationId(), participantId, correlationId);
        log.info("event=OUTING_GROUP_PARTICIPANT_ADDED outingId={} groupId={} participantId={} correlationId={}", outingId, link.getConversationId(), participantId, correlationId);
    }

    /** A cancelled registration must not retain an active group membership.
     * The active-membership check makes cancellation event replay harmless. */
    private void removeCancelledParticipant(JsonNode event) {
        JsonNode payload = event.path("payload");
        UUID outingId = UUID.fromString(required(payload, "eventId"));
        String participantId = required(payload, "registrationUserId");
        String correlationId = text(event, "correlationId");
        OutingGroupLinkEntity link = links.findById(outingId).orElse(null);
        if (link == null) return;
        if (participantId.equals(link.getOwnerUserId())) return;
        boolean active = conversations.get(link.getOwnerUserId(), link.getConversationId()).members().stream()
                .anyMatch(member -> participantId.equals(member.userId()) && member.status() == com.yeyamo_mobile.api.messaging_service.domain.MemberStatus.ACTIVE);
        if (!active) return;
        conversations.removeMember(link.getOwnerUserId(), link.getConversationId(), participantId, correlationId);
        log.info("event=OUTING_GROUP_PARTICIPANT_REMOVED outingId={} groupId={} participantId={} correlationId={}", outingId, link.getConversationId(), participantId, correlationId);
    }

    private static String required(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value;
    }
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
    private static String groupTitle(String title) {
        return title.length() <= 120 ? title : title.substring(0, 120);
    }
}
