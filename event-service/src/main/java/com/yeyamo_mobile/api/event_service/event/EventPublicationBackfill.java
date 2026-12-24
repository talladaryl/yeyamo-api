package com.yeyamo_mobile.api.event_service.event;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.SocialDistributionStatus;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;

/**
 * Donne une publication aux evenements deja publies qui n'en ont pas (T2-C 7.3).
 *
 * <p><strong>Le defaut repare.</strong> La diffusion sociale n'etait demandee qu'a
 * la CREATION, et seulement pour une sortie publique publiee d'emblee
 * ({@code immediatePublicOuting}, EventService:281). Un evenement de partenaire
 * nait DRAFT et se publie plus tard par sa propre route : ce chemin ne demandait
 * jamais rien. Les donnees de production le disent exactement -- deux sorties avec
 * leur {@code feed_post_id}, et l'evenement de partenaire en
 * {@code NOT_REQUESTED}, sans publication. C'est C7.</p>
 *
 * <p><strong>Ce qui est rattrape, et ce qui ne l'est pas.</strong> Uniquement un
 * evenement {@code PUBLISHED} qui n'a NI publication ({@code feedPostId} nul) NI
 * demande en cours ({@code NOT_REQUESTED}). Sont laisses tels quels :</p>
 * <ul>
 *   <li>un evenement dont la publication existe deja -- on n'en cree pas une
 *       seconde ;</li>
 *   <li>un evenement dont la diffusion a ete demandee puis REFUSEE par la
 *       moderation : ce refus est une decision, pas un oubli ;</li>
 *   <li>un brouillon, un evenement annule, suspendu ou archive -- publier ce qui
 *       n'est pas publie serait une decision, pas un rattrapage.</li>
 * </ul>
 *
 * <p><strong>Comment.</strong> La publication est creee par content-service en
 * recevant {@code event.published} : le rattrapage pose donc la demande et
 * reemet cet evenement, exactement comme le ferait une publication normale.
 * Aucune publication n'est fabriquee ici.</p>
 *
 * <p>Rejouable sans difference : la trace en base court-circuite tout passage
 * suivant, et la demande elle-meme est conditionnee a l'absence de publication.</p>
 */
@Component
public class EventPublicationBackfill implements ApplicationRunner {
    /** Change d'identifiant si un nouveau rattrapage devient necessaire. */
    static final String RUN_ID = "event.publication.v1";

    private static final Logger log = LoggerFactory.getLogger(EventPublicationBackfill.class);

    private final EventRepository events;
    private final EventPublicationBackfillRepository marks;
    private final EventPublisher publisher;

    public EventPublicationBackfill(EventRepository events, EventPublicationBackfillRepository marks,
            EventPublisher publisher) {
        this.events = events;
        this.marks = marks;
        this.publisher = publisher;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        try {
            republishOnce();
        } catch (RuntimeException failure) {
            // Un demarrage ne doit pas echouer pour un rattrapage : il sera retente.
            log.warn("event=EVENT_PUBLICATION_BACKFILL_POSTPONED reason={}", failure.getClass().getSimpleName());
        }
    }

    @Transactional
    public int republishOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        List<Event> published = events.findByStatus(EventStatus.PUBLISHED);
        int republished = 0;
        for (Event event : published) {
            if (!deservesAPublication(event)) {
                continue;
            }
            event.setPublishToFeed(true);
            event.setFeedDistributionStatus(SocialDistributionStatus.PROCESSING);
            Event saved = events.save(event);
            publisher.publishPublished(saved, null, null);
            republished++;
        }
        marks.save(new EventPublicationBackfillEntity(RUN_ID, republished, Instant.now()));
        log.info("event=EVENT_PUBLICATION_BACKFILL_DONE runId={} examined={} republished={}",
                RUN_ID, published.size(), republished);
        return republished;
    }

    /** Publie, sans publication et sans demande en cours : rien d'autre. */
    boolean deservesAPublication(Event event) {
        return event.getStatus() == EventStatus.PUBLISHED
                && event.getFeedPostId() == null
                && event.getFeedDistributionStatus() == SocialDistributionStatus.NOT_REQUESTED;
    }
}
