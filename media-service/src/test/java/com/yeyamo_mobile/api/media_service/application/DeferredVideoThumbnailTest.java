package com.yeyamo_mobile.api.media_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.application.MediaApplicationService.ThumbnailDispatcher;
import com.yeyamo_mobile.api.media_service.application.MediaApplicationService.UploadOutcome;
import com.yeyamo_mobile.api.media_service.application.thumbnail.ImageThumbnailStrategy;
import com.yeyamo_mobile.api.media_service.application.thumbnail.ThumbnailStrategy;
import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaStatus;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
import com.yeyamo_mobile.api.media_service.domain.model.ThumbnailStatus;
import com.yeyamo_mobile.api.media_service.infrastructure.persistence.InMemoryMediaQuotaRepository;

/**
 * R1 palier 1 : la vignette d'une <strong>vidéo</strong> est fabriquée hors de la
 * requête d'envoi, et celle d'une <strong>image</strong> ne l'est pas.
 *
 * <p>Le répartiteur est {@link ThumbnailDispatcher#INLINE} : la tâche s'exécute sur le
 * fil du test, donc les assertions ne courent pas après un fil virtuel. En production
 * c'est {@code VIRTUAL_THREAD}, lancé après la validation de la transaction.</p>
 */
class DeferredVideoThumbnailTest {

    /** Un en-tête MP4 valide : `policy.validate` reconnaît la vidéo à ses octets magiques. */
    private static final byte[] MP4 = {0, 0, 0, 20, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0};

    private final MediaUploadIdempotenceTests.MemoryRepository repo =
            new MediaUploadIdempotenceTests.MemoryRepository();
    private final MediaUploadIdempotenceTests.MemoryStorage storage =
            new MediaUploadIdempotenceTests.MemoryStorage();
    private final List<String> events = new ArrayList<>();
    private final MediaQuotaService quota = new MediaQuotaService(new InMemoryMediaQuotaRepository(),
            52428800L, 524288000L, 26214400L, 26214400L, 104857600L, 52428800L, 262144000L, 1073741824L);

    /** Une fabrique de vignette vidéo prévisible, qui compte ses appels. */
    private final CountingVideoStrategy video = new CountingVideoStrategy();

    private MediaApplicationService service(boolean async, ThumbnailDispatcher dispatcher) {
        return new MediaApplicationService(repo, storage,
                (event, media, correlation, owner) -> events.add(event),
                new MediaContentPolicy(100_000, 100_000),
                List.of(new ImageThumbnailStrategy(100, 100), video),
                quota, new AudioTranscodingService(false, "ffmpeg", 60L), async, dispatcher);
    }

    // ---- 1. La vidéo : la réponse part avant la vignette --------------------

    @Test
    @DisplayName("L'envoi d'une vidéo rend READY avec une vignette PENDING, sans appeler ffmpeg")
    void videoUploadReturnsBeforeTheThumbnail() {
        // Le répartiteur ne fait rien : on observe l'état exact au retour de l'envoi.
        MediaApplicationService service = service(true, task -> { });

        UploadOutcome outcome = service.uploadWithOutcome("user-1", "clip.mp4", "video/mp4", MP4,
                null, null, null, "c1", null, false, null, null, null, null, null, null);

        assertTrue(outcome.created());
        // READY, et non PROCESSING : `metadata()` refuse un média non READY, donc
        // une vidéo en PROCESSING serait illisible dans le Feed — pas seulement
        // privée de vignette — pendant toute la durée d'ffmpeg.
        assertEquals(MediaStatus.READY, outcome.media().getStatus());
        assertTrue(outcome.media().readable(), "la vidéo doit être lisible dès la réponse");
        assertEquals(ThumbnailStatus.PENDING, outcome.media().getThumbnailStatus());
        assertEquals(0, video.calls, "ffmpeg ne doit pas tourner dans la requête");
        assertTrue(events.contains("media.processing"));
        assertNull(outcome.media().getThumbnailKey());
    }

    @Test
    @DisplayName("La vignette différée fait passer la vidéo en READY")
    void deferredThumbnailPromotesToReady() {
        MediaApplicationService service = service(true, ThumbnailDispatcher.INLINE);

        UploadOutcome outcome = service.uploadWithOutcome("user-1", "clip.mp4", "video/mp4", MP4,
                null, null, null, "c1", null, false, null, null, null, null, null, null);

        MediaAsset stored = repo.findById(outcome.media().getId()).orElseThrow();
        assertEquals(1, video.calls);
        assertEquals(MediaStatus.READY, stored.getStatus());
        assertEquals(ThumbnailStatus.READY, stored.getThumbnailStatus());
        assertNotNull(stored.getThumbnailKey());
        assertTrue(events.contains("media.ready"));
    }

    @Test
    @DisplayName("Une vignette différée qui échoue laisse quand même la vidéo READY")
    void failedDeferredThumbnailStillReleasesTheVideo() {
        video.explode = true;
        MediaApplicationService service = service(true, ThumbnailDispatcher.INLINE);

        UploadOutcome outcome = service.uploadWithOutcome("user-1", "clip.mp4", "video/mp4", MP4,
                null, null, null, "c1", null, false, null, null, null, null, null, null);

        MediaAsset stored = repo.findById(outcome.media().getId()).orElseThrow();
        // Le point important : `readable()` ne regarde que `status`. Rester en
        // PROCESSING rendrait la vidéo inlisable pour toujours.
        assertEquals(MediaStatus.READY, stored.getStatus());
        assertEquals(ThumbnailStatus.FAILED, stored.getThumbnailStatus());
        assertTrue(events.contains("media.thumbnail_failed"));
    }

    // ---- 2. L'image : rien ne change ---------------------------------------

    @Test
    @DisplayName("Une image reste READY au retour, vignette comprise")
    void imageKeepsItsSynchronousThumbnail() throws Exception {
        MediaApplicationService service = service(true, task -> {
            throw new AssertionError("une image ne doit rien différer");
        });

        UploadOutcome outcome = service.uploadWithOutcome("user-1", "photo.png", "image/png", png(),
                null, null, null, "c1", null, false, null, null, null, null, null, null);

        assertEquals(MediaStatus.READY, outcome.media().getStatus());
        assertEquals(ThumbnailStatus.READY, outcome.media().getThumbnailStatus());
        assertNotNull(outcome.media().getThumbnailKey());
        assertTrue(events.contains("media.ready"));
    }

    // ---- 3. Le drapeau coupé : l'ancien comportement exact -----------------

    @Test
    @DisplayName("media.video.async-thumbnail=false garde la vignette vidéo synchrone")
    void flagOffKeepsTheOldBehaviour() {
        MediaApplicationService service = service(false, task -> {
            throw new AssertionError("rien ne doit être différé quand le drapeau est coupé");
        });

        UploadOutcome outcome = service.uploadWithOutcome("user-1", "clip.mp4", "video/mp4", MP4,
                null, null, null, "c1", null, false, null, null, null, null, null, null);

        assertEquals(1, video.calls);
        assertEquals(MediaStatus.READY, outcome.media().getStatus());
        assertEquals(ThumbnailStatus.READY, outcome.media().getThumbnailStatus());
    }

    // ---- 4. L'idempotence survit au chemin différé -------------------------

    @Test
    @DisplayName("Renvoyer la même vidéo réutilise le média, sans second ffmpeg")
    void identicalVideoIsReusedWithoutRunningFfmpegAgain() {
        MediaApplicationService service = service(true, ThumbnailDispatcher.INLINE);
        UploadOutcome first = service.uploadWithOutcome("user-1", "clip.mp4", "video/mp4", MP4,
                null, null, null, "c1", null, false, null, null, null, null, null, null);
        int callsAfterFirst = video.calls;

        UploadOutcome second = service.uploadWithOutcome("user-1", "clip.mp4", "video/mp4", MP4,
                null, null, null, "c2", null, false, null, null, null, null, null, null);

        assertEquals(first.media().getId(), second.media().getId());
        assertEquals(false, second.created());
        assertEquals(callsAfterFirst, video.calls, "la réutilisation ne refait pas la vignette");
        assertEquals(1, repo.data.size());
    }

    private static byte[] png() throws Exception {
        BufferedImage image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /** Remplace ffmpeg : prévisible, et compte ses appels. */
    private static final class CountingVideoStrategy implements ThumbnailStrategy {
        int calls;
        boolean explode;

        @Override
        public boolean supports(MediaType type) {
            return type == MediaType.VIDEO;
        }

        @Override
        public Thumbnail generate(byte[] original, String contentType) {
            calls += 1;
            if (explode) throw new IllegalStateException("FFmpeg thumbnail timeout");
            return new Thumbnail(new byte[] {1, 2, 3}, "image/jpeg", 480, 270, 1_000L);
        }
    }
}
