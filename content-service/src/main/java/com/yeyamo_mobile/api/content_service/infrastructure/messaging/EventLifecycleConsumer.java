package com.yeyamo_mobile.api.content_service.infrastructure.messaging;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.content_service.domain.model.Post;
import com.yeyamo_mobile.api.content_service.domain.port.PostRepository;
import com.yeyamo_mobile.api.content_service.application.port.ContentOutboxPort;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.EventSocialDistributionRepository;

/**
 * Tient la publication automatique d'un evenement a jour (T2-D 5.2).
 *
 * <p><strong>Ce qui manquait.</strong> content-service publiait la publication
 * automatique a {@code event.published}, puis ne la regardait plus jamais. Un
 * evenement renomme gardait son ancien titre dans le fil, une couverture
 * remplacee n'y changeait rien, et un evenement ANNULE y restait comme s'il
 * allait avoir lieu -- avec son bouton d'action toujours actif.</p>
 *
 * <p><strong>Ce qui est conserve, et pourquoi.</strong> Le texte ecrit par
 * l'organisateur, les commentaires, les mentions j'aime et les partages ne sont
 * PAS touches. Ce sont des paroles de personnes reelles : un renommage de
 * l'evenement ne les reecrit pas, et une annulation ne les efface pas. La
 * publication reste visible ; c'est sa carte qui dit « Evenement annule ».</p>
 *
 * <p><strong>Idempotent et tolerant au desordre.</strong> Kafka ne garantit
 * l'ordre que par partition : une annulation suivie d'une mise a jour peut
 * arriver a l'envers, et un message rejoue arrive deux fois.
 * {@code Post.acceptsReferenceEvent} compare l'instant du message a celui du
 * dernier applique, et refuse tout ce qui n'est pas plus recent.</p>
 *
 * <p><strong>Un groupe de consommateurs a part.</strong> Le curseur de ce
 * consommateur ne doit pas etre partage avec celui de la distribution : un
 * message de cycle de vie ne doit jamais faire avancer -- ni bloquer -- le
 * traitement d'une publication.</p>
 */
@Component
public class EventLifecycleConsumer {

    private static final String EVENT_UPDATED = "event.updated";
    private static final String EVENT_CANCELLED = "event.cancelled";

    private static final Logger log = LoggerFactory.getLogger(EventLifecycleConsumer.class);

    private final ObjectMapper mapper;
    private final EventSocialDistributionRepository distributions;
    private final PostRepository posts;
    private final ContentOutboxPort outbox;

    public EventLifecycleConsumer(ObjectMapper mapper, EventSocialDistributionRepository distributions,
            PostRepository posts,
            @org.springframework.beans.factory.annotation.Autowired(required = false) ContentOutboxPort outbox) {
        this.mapper = mapper;
        this.distributions = distributions;
        this.posts = posts;
        this.outbox = outbox;
    }

    @KafkaListener(
            topics = "${yeyamo.kafka.topics.event-events:event.events}",
            groupId = "${spring.kafka.consumer.group-id:content-service}-event-lifecycle")
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        String eventType = text(event, "eventType");
        if (!EVENT_UPDATED.equals(eventType) && !EVENT_CANCELLED.equals(eventType)) {
            return;
        }
        if (event.path("eventVersion").asInt(0) != 1) {
            throw new IllegalArgumentException("Unsupported event version");
        }
        JsonNode payload = event.path("payload");
        String rawEventId = text(payload, "eventId");
        if (rawEventId == null) {
            return;
        }
        Instant occurredAt = instant(text(event, "occurredAt"));
        if (occurredAt == null) {
            // Sans date, on ne peut pas savoir si ce message est le plus recent :
            // l'appliquer pourrait revenir en arriere.
            log.warn("event=OUTING_POST_LIFECYCLE_IGNORED reason=NO_OCCURRED_AT eventType={}", eventType);
            return;
        }
        apply(eventType, UUID.fromString(rawEventId), text(payload, "title"),
                uuid(payload, "coverMediaId"), occurredAt);
    }

    /** Visible pour les tests : le travail, sans Kafka. */
    @Transactional
    public boolean apply(String eventType, UUID eventId, String title, UUID coverMediaId, Instant occurredAt) {
        UUID postId = distributions.findByEventIdForUpdate(eventId)
                .map(distribution -> distribution.getPostId())
                .orElse(null);
        if (postId == null) {
            // Aucune publication automatique pour cet evenement -- prive, ou
            // distribution non demandee. Il n'y a rien a mettre a jour.
            return false;
        }
        Optional<Post> found = posts.findById(postId);
        if (found.isEmpty()) {
            return false;
        }
        Post post = found.get();
        boolean changed = EVENT_CANCELLED.equals(eventType)
                ? post.applyReferenceCancellation(occurredAt)
                : post.applyReferenceUpdate(title, coverMediaId, occurredAt);
        if (!changed) {
            // Message plus ancien que l'etat deja ecrit, ou rejoue.
            log.info("event=OUTING_POST_LIFECYCLE_STALE eventType={} postId={}", eventType, postId);
            return false;
        }
        posts.save(post);
        /*
         * `content.post.updated` est reemis : c'est ce que feed-service ecoute
         * pour reprojeter une publication. Sans cela, le fil garderait l'ancien
         * titre, l'ancienne couverture et n'apprendrait jamais l'annulation --
         * la correction s'arreterait a la base de content-service.
         *
         * L'acteur est l'organisateur de la publication : c'est son evenement
         * qui change, et aucun autre compte n'agit ici.
         */
        if (outbox != null) {
            outbox.append("content.post.updated", post, eventId.toString(), post.getAuthorId());
        }
        log.info("event=OUTING_POST_LIFECYCLE_APPLIED eventType={} postId={} referenceState={}",
                eventType, postId, post.getReferenceState());
        return true;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static UUID uuid(JsonNode node, String field) {
        String value = text(node, field);
        return value == null || value.isBlank() ? null : UUID.fromString(value);
    }

    private static Instant instant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (RuntimeException notAnInstant) {
            return null;
        }
    }
}
