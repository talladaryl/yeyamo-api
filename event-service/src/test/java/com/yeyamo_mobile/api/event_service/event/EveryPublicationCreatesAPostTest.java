package com.yeyamo_mobile.api.event_service.event;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.SocialDistributionStatus;
import com.yeyamo_mobile.api.event_service.models.Event;

/**
 * T2-C 7 — C7 : un evenement publie n'apparaissait nulle part.
 *
 * <p><strong>La cause racine.</strong> La diffusion sociale n'etait demandee qu'a
 * la CREATION, et seulement pour une sortie publique publiee d'emblee --
 * {@code immediatePublicOuting} (EventService:281). Un evenement de partenaire
 * nait {@code DRAFT} et se publie plus tard par sa propre route : ce chemin ne
 * demandait jamais rien, donc content-service ne recevait aucune demande et
 * aucune publication n'etait creee.</p>
 *
 * <p><strong>Ce que la production a montre.</strong> Deux sorties d'explorateur
 * avec {@code feed} et {@code story} en {@code PUBLISHED} et {@code feed_post_id}
 * renseigne ; l'evenement de partenaire en {@code NOT_REQUESTED}, sans
 * publication. Le rattrapage concerne donc exactement un evenement aujourd'hui.</p>
 */
class EveryPublicationCreatesAPostTest {

    private final EventPublicationBackfill backfill = new EventPublicationBackfill(null, null, null);

    private Event event(EventStatus status, SocialDistributionStatus feed, java.util.UUID postId) {
        Event event = new Event();
        event.setStatus(status);
        event.setFeedDistributionStatus(feed);
        event.setStoryDistributionStatus(SocialDistributionStatus.NOT_REQUESTED);
        event.setFeedPostId(postId);
        event.setStartAt(Instant.now().plus(2, ChronoUnit.DAYS));
        event.setEndAt(Instant.now().plus(3, ChronoUnit.DAYS));
        return event;
    }

    /** Le cas de production : publie, sans publication, sans demande. */
    @Test
    void aPublishedEventWithoutAPostIsCaughtUp() {
        assertTrue(backfill.deservesAPublication(
                event(EventStatus.PUBLISHED, SocialDistributionStatus.NOT_REQUESTED, null)));
    }

    /** Une publication existante n'est jamais dupliquee. */
    @Test
    void anEventThatAlreadyHasAPostIsLeftAlone() {
        assertFalse(backfill.deservesAPublication(
                event(EventStatus.PUBLISHED, SocialDistributionStatus.PUBLISHED, java.util.UUID.randomUUID())));
    }

    /** Une demande en cours n'est pas reposee : le rattrapage ne double rien. */
    @Test
    void anEventWithARequestInFlightIsLeftAlone() {
        assertFalse(backfill.deservesAPublication(
                event(EventStatus.PUBLISHED, SocialDistributionStatus.PROCESSING, null)));
        assertFalse(backfill.deservesAPublication(
                event(EventStatus.PUBLISHED, SocialDistributionStatus.PENDING_MODERATION, null)));
    }

    /**
     * Un echec ou un ecartement est une DECISION deja prise, pas un oubli.
     *
     * <p>Le rattrapage ne les contourne pas : seul {@code NOT_REQUESTED} -- « on
     * n'a jamais rien demande » -- en declenche un. Un {@code FAILED} ou un
     * {@code SKIPPED_NO_MEDIA} a deja ete traite ; le reposer en boucle a chaque
     * demarrage serait pire que de le laisser visible tel quel.</p>
     */
    @Test
    void anAlreadyDecidedDistributionIsNotOverridden() {
        for (SocialDistributionStatus decided : java.util.List.of(
                SocialDistributionStatus.FAILED,
                SocialDistributionStatus.SKIPPED_NO_MEDIA,
                SocialDistributionStatus.SKIPPED_PRIVATE_EVENT,
                SocialDistributionStatus.PUBLISHED)) {
            assertFalse(backfill.deservesAPublication(event(EventStatus.PUBLISHED, decided, null)),
                    decided + " a deja ete tranche : le rattrapage ne le repose pas");
        }
    }

    /** Ce qui n'est pas publie n'est pas publie par un rattrapage. */
    @Test
    void whatIsNotPublishedStaysUnpublished() {
        for (EventStatus status : EventStatus.values()) {
            if (status == EventStatus.PUBLISHED) continue;
            assertFalse(backfill.deservesAPublication(
                    event(status, SocialDistributionStatus.NOT_REQUESTED, null)),
                    status + " ne doit pas etre publie par le rattrapage");
        }
    }

    /** Les deux chemins de publication demandent la diffusion, une seule fois. */
    @Test
    void bothPublicationPathsRequestTheDistributionOnce() {
        String service = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/service/EventService.java"));
        assertTrue(service.contains("requestSocialDistributionOnce(event);"),
                "la route du partenaire doit la demander");
        String once = method(service, "private void requestSocialDistributionOnce(Event event) {");
        assertTrue(once.contains("event.getFeedPostId() != null"), "idempotent : pas de seconde publication");
        assertTrue(once.contains("SocialDistributionStatus.NOT_REQUESTED"), "ni de seconde demande");

        String admin = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/service/AdminEventService.java"));
        assertTrue(admin.contains("requestSocialDistributionOnce(e);"),
                "la transition d'administrateur aussi");
    }

    /** Le rattrapage reemet l'evenement plutot que de fabriquer une publication. */
    @Test
    void theCatchupRepublishesInsteadOfFabricating() {
        String source = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/event_service/event/EventPublicationBackfill.java"));
        assertTrue(source.contains("publisher.publishPublished(saved, null, null);"));
        assertTrue(source.contains("if (marks.existsById(RUN_ID))"), "rejouable sans difference");
        assertTrue(source.contains("event.publication.v1"));
    }

    /** Le type d'activite voyage jusqu'a la publication, pour son libelle. */
    @Test
    void theActivityKindReachesThePost() {
        String consumer = read(Path.of("..").resolve(
                "content-service/src/main/java/com/yeyamo_mobile/api/content_service/infrastructure/messaging/EventSocialDistributionConsumer.java"));
        assertTrue(consumer.contains("text(payload, \"activityKind\")"));

        String target = read(Path.of("..").resolve(
                "content-service/src/main/java/com/yeyamo_mobile/api/content_service/application/EventSocialDistributionTargetService.java"));
        assertTrue(target.contains("command.activityKind()"));

        String response = read(Path.of("..").resolve(
                "content-service/src/main/java/com/yeyamo_mobile/api/content_service/interfaces/rest/PostResponse.java"));
        assertTrue(response.contains("String referenceSubtype"));
        assertTrue(response.contains("p.getReferenceSubtype()"));

        String migration = read(Path.of("..").resolve(
                "content-service/src/main/resources/db/migration/V17__post_reference_subtype.sql"));
        assertTrue(migration.contains("ADD COLUMN IF NOT EXISTS reference_subtype"));
    }

    private String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(start >= 0, "methode introuvable : " + signature);
        int depth = 0;
        for (int i = source.indexOf('{', start); i < source.length(); i++) {
            if (source.charAt(i) == '{') depth++;
            if (source.charAt(i) == '}' && --depth == 0) return source.substring(start, i + 1);
        }
        throw new IllegalStateException("corps non termine");
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }
}
