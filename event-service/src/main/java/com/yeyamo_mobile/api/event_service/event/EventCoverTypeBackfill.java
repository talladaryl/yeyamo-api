package com.yeyamo_mobile.api.event_service.event;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.partner.MediaOwnershipClient;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;

/**
 * Rattrapage de la NATURE des couvertures d'evenement (F2.2).
 *
 * <p><strong>Ce qu'il repare.</strong> Les evenements crees avant F2.2 portent un
 * {@code cover_media_id} sans {@code cover_media_type} : impossible de savoir s'il
 * faut poser le badge de lecture sur leur carte. Le type est demande une fois a
 * media-service, puis stocke -- apres quoi plus aucune requete n'est necessaire.</p>
 *
 * <p><strong>Il REESSAIE SEUL, et c'est le point demande.</strong> La trace n'est
 * ecrite que lorsqu'il ne reste PLUS AUCUN evenement en attente. Tant qu'il en
 * reste -- media-service injoignable, un media supprime, un lot plus grand que la
 * borne -- aucune marque n'est posee, donc le demarrage suivant reprend le
 * travail. Un media-service en panne ne fige pas le rattrapage pour toujours.</p>
 *
 * <p><strong>Borne par passage.</strong> Au plus {@value #MAX_PER_RUN} evenements,
 * pour qu'un demarrage ne devienne pas un travail de plusieurs minutes. Le reste
 * suit au demarrage d'apres.</p>
 *
 * <p><strong>Il ne peut pas empecher le demarrage.</strong> Toute erreur est
 * avalee et journalisee : une couverture sans badge est un defaut d'affichage,
 * pas une panne.</p>
 *
 * <p>Le journal ne porte que des comptes et des identifiants d'evenement.</p>
 */
@Component
public class EventCoverTypeBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EventCoverTypeBackfill.class);

    /** L'identifiant de la trace : un seul rattrapage, une seule ligne. */
    static final String RUN_ID = "F2.2-cover-media-type";

    /** Le nombre maximum d'evenements traites par demarrage. */
    static final int MAX_PER_RUN = 500;

    private final EventRepository events;
    private final EventCoverTypeBackfillRepository marks;
    private final MediaOwnershipClient media;

    public EventCoverTypeBackfill(EventRepository events, EventCoverTypeBackfillRepository marks,
            @Autowired(required = false) MediaOwnershipClient media) {
        this.events = events;
        this.marks = marks;
        this.media = media;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        try {
            resolveOnce();
        } catch (RuntimeException failure) {
            // Un demarrage ne doit pas echouer pour un rattrapage : il sera retente.
            log.warn("event=EVENT_COVER_TYPE_BACKFILL_POSTPONED reason={}", failure.getClass().getSimpleName());
        }
    }

    /**
     * Un passage.
     *
     * @return le nombre de types resolus pendant ce passage
     */
    @Transactional
    public int resolveOnce() {
        if (marks.existsById(RUN_ID)) {
            return 0;
        }
        if (media == null) {
            // Sans client media, il n'y a rien a demander. On ne pose AUCUNE marque :
            // un contexte correctement configure reprendra le travail.
            log.info("event=EVENT_COVER_TYPE_BACKFILL_SKIPPED reason=NO_MEDIA_CLIENT");
            return 0;
        }

        List<Event> pending = events.findWithUnknownCoverType(PageRequest.of(0, MAX_PER_RUN));
        int resolved = 0;
        for (Event event : pending) {
            String type = media.mediaTypeOf(event.getCoverMediaId()).orElse(null);
            if (type == null) {
                // media-service n'a pas repondu, ou ne connait plus ce media. On
                // laisse le type inconnu : la carte se comporte comme avant, et le
                // demarrage suivant reessaiera.
                continue;
            }
            event.setCoverMediaType(type);
            events.save(event);
            resolved++;
        }

        long remaining = events.countWithUnknownCoverType();
        if (remaining == 0) {
            marks.save(new EventCoverTypeBackfillEntity(RUN_ID, resolved, 0, Instant.now()));
            log.info("event=EVENT_COVER_TYPE_BACKFILL_DONE resolved={} remaining=0", resolved);
        } else {
            // PAS de marque : il reste du travail, et le prochain demarrage le reprend.
            log.info("event=EVENT_COVER_TYPE_BACKFILL_PARTIAL resolved={} remaining={}", resolved, remaining);
        }
        return resolved;
    }
}
