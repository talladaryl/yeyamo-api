package com.yeyamo_mobile.api.media_service.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.application.MediaApplicationService.ThumbnailRetryOutcome;
import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;

/** Counting and isolation behaviour of the startup thumbnail catch-up. */
class ThumbnailBackfillRunnerTests {

    private final MediaApplicationService service = mock(MediaApplicationService.class);

    @Test
    void countsEachOutcomeApartAndKeepsGoingAfterAnIsolatedFailure() {
        MediaAsset regenerated = asset();
        MediaAsset missing = asset();
        MediaAsset failed = asset();
        MediaAsset thrown = asset();
        MediaAsset afterThrow = asset();
        when(service.withFailedThumbnail(MediaType.VIDEO, 50))
                .thenReturn(List.of(regenerated, missing, failed, thrown, afterThrow));
        when(service.retryThumbnail(regenerated.getId())).thenReturn(ThumbnailRetryOutcome.REGENERATED);
        when(service.retryThumbnail(missing.getId())).thenReturn(ThumbnailRetryOutcome.CONTENT_MISSING);
        when(service.retryThumbnail(failed.getId())).thenReturn(ThumbnailRetryOutcome.FAILED);
        when(service.retryThumbnail(thrown.getId())).thenThrow(new IllegalStateException("ffmpeg exploded"));
        when(service.retryThumbnail(afterThrow.getId())).thenReturn(ThumbnailRetryOutcome.REGENERATED);

        new ThumbnailBackfillRunner(service, 50).backfill();

        // The media after the throwing one must still have been attempted:
        // one unreadable file may not strand the rest of the backlog.
        verify(service).retryThumbnail(afterThrow.getId());
        verify(service, times(5)).retryThumbnail(any(UUID.class));
    }

    @Test
    void onlyLooksAtVideoAndRespectsTheConfiguredBatchSize() {
        when(service.withFailedThumbnail(MediaType.VIDEO, 7)).thenReturn(List.of());

        new ThumbnailBackfillRunner(service, 7).backfill();

        verify(service).withFailedThumbnail(MediaType.VIDEO, 7);
        verify(service, never()).retryThumbnail(any(UUID.class));
    }

    @Test
    void stopsQuietlyWhenTheCandidateQueryItselfFails() {
        when(service.withFailedThumbnail(any(), anyInt())).thenThrow(new IllegalStateException("database down"));

        // Must not propagate: this runs on a background thread at startup and an
        // escaping exception would only produce an unhandled-exception trace.
        assertDoesNotThrow(() -> new ThumbnailBackfillRunner(service, 50).backfill());
        verify(service, never()).retryThumbnail(any(UUID.class));
    }

    /**
     * C3 M2.5. Le rattrapage reprend aussi les {@code PENDING}.
     *
     * <p>C'est le defaut qui laissait les vignettes de Daryl bloquees : la tache
     * differee ne tourne qu'une fois, en memoire, et le conteneur mourait avant
     * sa fin. Sans ce rattrapage, la ligne restait {@code PENDING} pour
     * toujours -- aucune requete ne la regardait.</p>
     */
    @Test
    void picksUpVideosStrandedInPendingAsWellAsFailed() {
        MediaAsset failed = asset();
        MediaAsset pending = asset();
        when(service.withFailedThumbnail(MediaType.VIDEO, 50)).thenReturn(List.of(failed));
        when(service.withPendingThumbnail(MediaType.VIDEO, 50)).thenReturn(List.of(pending));
        when(service.retryThumbnail(any(UUID.class))).thenReturn(ThumbnailRetryOutcome.REGENERATED);

        new ThumbnailBackfillRunner(service, 50).backfill();

        verify(service).retryThumbnail(failed.getId());
        verify(service).retryThumbnail(pending.getId());
        verify(service, times(2)).retryThumbnail(any(UUID.class));
    }

    @Test
    void anEmptyPendingListAddsNothing() {
        when(service.withFailedThumbnail(MediaType.VIDEO, 50)).thenReturn(List.of());
        when(service.withPendingThumbnail(MediaType.VIDEO, 50)).thenReturn(List.of());

        new ThumbnailBackfillRunner(service, 50).backfill();

        verify(service).withPendingThumbnail(MediaType.VIDEO, 50);
        verify(service, never()).retryThumbnail(any(UUID.class));
    }

    private MediaAsset asset() {
        MediaAsset media = new MediaAsset();
        media.setId(UUID.randomUUID());
        media.setType(MediaType.VIDEO);
        return media;
    }
}
