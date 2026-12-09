package com.yeyamo_mobile.api.media_service.application;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;

/**
 * One-shot catch-up for video thumbnails left in {@code FAILED}.
 *
 * <p>Every video uploaded while ffmpeg was absent from the image was stored
 * with {@code thumbnailStatus=FAILED} and shows as a black tile in the feed and
 * on the profile. Installing ffmpeg fixes new uploads but does nothing for the
 * existing ones; this runner regenerates them.</p>
 *
 * <p>C4 T1 : il reprend aussi les miniatures dont la CLE n'est pas servable par
 * le magasin actif -- le defaut qui rendait 400 toutes les miniatures de
 * production -- et, pour ce cas-la seulement, les IMAGES autant que les videos.</p>
 *
 * <p>C3 M2.5 : il reprend aussi les {@code PENDING}. ffmpeg EST bien dans l'image
 * de production -- {@code docker-compose.yml:889} pose {@code INSTALL_FFMPEG=true}
 * et {@code extends} le transmet, ce que la configuration resolue confirme -- donc
 * la cause des vignettes manquantes n'etait pas son absence, mais une tache
 * differee qui ne revenait jamais.</p>
 *
 * <p>Disabled unless {@code media.thumbnails.backfill-on-startup=true}: it is a
 * repair task, not part of normal operation.</p>
 */
@Component
@ConditionalOnProperty(prefix = "media.thumbnails", name = "backfill-on-startup", havingValue = "true")
public class ThumbnailBackfillRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(ThumbnailBackfillRunner.class);

    private final MediaApplicationService service;
    private final int batchSize;

    public ThumbnailBackfillRunner(MediaApplicationService service,
            @Value("${media.thumbnails.backfill-batch-size:50}") int batchSize) {
        this.service = service;
        this.batchSize = batchSize;
    }

    /**
     * Hands the work to a separate thread. Running it inline would hold up the
     * readiness probe: one ffmpeg pass costs up to
     * {@code media.video.ffmpeg-timeout-seconds} per video, so a full batch
     * could exceed the healthcheck's start period and have the container
     * declared unhealthy while it is in fact repairing itself.
     */
    @Override
    public void run(ApplicationArguments args) {
        Thread.ofVirtual().name("thumbnail-backfill").start(this::backfill);
    }

    /** Package-private so a test can run it synchronously. */
    void backfill() {
        int regenerated = 0;
        int skippedMissing = 0;
        int failed = 0;
        List<MediaAsset> candidates;
        try {
            // C3 M2.5. Les deux etats bloques, et non le seul FAILED.
            //
            // Une video peut rester en PENDING pour toujours : sa vignette est
            // fabriquee par une tache differee, en memoire, qui ne tourne qu'une
            // fois. Si le conteneur meurt entre la validation de la transaction et
            // la fin d'ffmpeg -- ce qui arrivait, le pic de tas de l'original le
            // provoquait -- plus rien ne la reprend. C'est ce que Daryl a observe.
            //
            // Les doublons sont impossibles : un media a un seul thumbnailStatus,
            // donc les deux listes sont disjointes par construction.
            List<MediaAsset> stranded = new java.util.ArrayList<>(
                    service.withFailedThumbnail(MediaType.VIDEO, batchSize));
            stranded.addAll(service.withPendingThumbnail(MediaType.VIDEO, batchSize));
            // C4 T1. Troisieme categorie, et la plus nombreuse en production : les
            // miniatures enregistrees sous une cle sans le marqueur du magasin R2.
            // Elles sont en READY, donc invisibles aux deux requetes ci-dessus.
            //
            // Et les IMAGES y entrent, alors que les deux premieres categories ne
            // regardent que les videos : une miniature d'image etait fabriquee
            // correctement et enregistree au mauvais endroit, ce qui n'a rien a
            // voir avec ffmpeg.
            stranded.addAll(service.withUnservableThumbnail(MediaType.VIDEO, batchSize));
            stranded.addAll(service.withUnservableThumbnail(MediaType.IMAGE, batchSize));
            candidates = stranded;
        } catch (RuntimeException unavailable) {
            log.warn("event=THUMBNAIL_BACKFILL_ABORTED reason=candidates_unavailable message={}",
                    unavailable.getMessage());
            return;
        }

        for (MediaAsset media : candidates) {
            // One media at a time, and one isolated failure never stops the run:
            // a single unreadable file must not strand the rest of the backlog.
            try {
                switch (service.retryThumbnail(media.getId())) {
                    case REGENERATED -> regenerated++;
                    case CONTENT_MISSING -> {
                        skippedMissing++;
                        log.info("event=THUMBNAIL_BACKFILL_SKIPPED mediaId={} reason=content_missing", media.getId());
                    }
                    case FAILED -> failed++;
                }
            } catch (RuntimeException isolated) {
                failed++;
                log.warn("event=THUMBNAIL_BACKFILL_ERROR mediaId={} message={}", media.getId(), isolated.getMessage());
            }
        }

        log.info("event=THUMBNAIL_BACKFILL_DONE scanned={} regenerated={} skippedMissing={} failed={}",
                candidates.size(), regenerated, skippedMissing, failed);
    }
}
