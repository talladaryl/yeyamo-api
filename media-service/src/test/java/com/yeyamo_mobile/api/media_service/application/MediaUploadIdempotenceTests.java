package com.yeyamo_mobile.api.media_service.application;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.application.MediaApplicationService.UploadOutcome;
import com.yeyamo_mobile.api.media_service.application.port.ObjectStoragePort;
import com.yeyamo_mobile.api.media_service.application.thumbnail.ImageThumbnailStrategy;
import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaStatus;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
import com.yeyamo_mobile.api.media_service.domain.model.ThumbnailStatus;
import com.yeyamo_mobile.api.media_service.domain.port.MediaRepository;
import com.yeyamo_mobile.api.media_service.infrastructure.persistence.InMemoryMediaQuotaRepository;

/**
 * Idempotent upload (A3): identical bytes from the same owner give back the
 * existing media instead of a 409, and repair it when its file has gone.
 */
class MediaUploadIdempotenceTests {

    private final MemoryRepository repo = new MemoryRepository();
    private final MemoryStorage storage = new MemoryStorage();
    private final List<String> events = new ArrayList<>();
    private final InMemoryMediaQuotaRepository quotaRepo = new InMemoryMediaQuotaRepository();
    private final MediaQuotaService quota = new MediaQuotaService(quotaRepo,
            52428800L, 524288000L, 26214400L, 26214400L, 104857600L, 52428800L, 262144000L, 1073741824L);
    private final MediaApplicationService service = new MediaApplicationService(
            repo, storage, (event, media, correlation, owner) -> events.add(event),
            new MediaContentPolicy(100000, 100000), List.of(new ImageThumbnailStrategy(100, 100)),
            quota, new AudioTranscodingService(false, "ffmpeg", 60L));

    // ---- 1. First upload ----------------------------------------------------

    @Test
    void firstUploadCreatesAndCountsQuotaOnce() throws Exception {
        byte[] png = image();

        UploadOutcome outcome = upload("user-1", "photo.png", png);

        assertTrue(outcome.created());
        assertEquals(MediaStatus.READY, outcome.media().getStatus());
        assertEquals(1, repo.data.size());
        assertEquals(png.length, usedToday("user-1"));
    }

    // ---- 2. Second identical upload, same owner -----------------------------

    @Test
    void secondIdenticalUploadReusesWithoutStoringOrCountingAgain() throws Exception {
        byte[] png = image();
        UploadOutcome first = upload("user-1", "photo.png", png);
        long quotaAfterFirst = usedToday("user-1");
        int writesAfterFirst = storage.writes;
        events.clear();

        UploadOutcome second = upload("user-1", "same-photo-renamed.png", png);

        assertFalse(second.created(), "a reuse is not a creation");
        assertEquals(first.media().getId(), second.media().getId(), "the same media comes back");
        assertEquals(1, repo.data.size(), "no second row");
        assertEquals(writesAfterFirst, storage.writes, "no write to storage");
        assertEquals(quotaAfterFirst, usedToday("user-1"), "the owner is not charged twice");
        assertEquals(List.of(), events, "no creation event");
    }

    /**
     * The reuse must survive the owner being at their ceiling: nothing new is
     * stored, so there is nothing to refuse.
     */
    @Test
    void reuseIsNotRefusedWhenTheDailyQuotaIsAlreadyExhausted() throws Exception {
        byte[] png = image();
        UploadOutcome first = upload("user-1", "photo.png", png);
        quota.recordUpload("user-1", MediaType.IMAGE, 52428800L);

        UploadOutcome second = upload("user-1", "photo.png", png);

        assertFalse(second.created());
        assertEquals(first.media().getId(), second.media().getId());
    }

    // ---- 3. Same bytes, another owner ---------------------------------------

    @Test
    void sameBytesFromAnotherOwnerCreateASeparateMedia() throws Exception {
        byte[] png = image();
        UploadOutcome mine = upload("user-1", "photo.png", png);

        UploadOutcome theirs = upload("user-2", "photo.png", png);

        assertTrue(theirs.created());
        assertNotEquals(mine.media().getId(), theirs.media().getId());
        assertEquals(2, repo.data.size());
    }

    // ---- 4. Same bytes, different visibility --------------------------------

    /**
     * Storage visibility is derived from the resolved media type, and the type
     * is resolved from the bytes, so identical bytes normally resolve to the
     * same visibility. The guard is exercised by planting a row whose type
     * disagrees — the state a future change making visibility a request
     * parameter would produce — and asserting that the existing media is never
     * flipped from private to public.
     */
    @Test
    void sameBytesWithADifferentVisibilityConflictAndCarryTheExistingId() throws Exception {
        byte[] png = image();
        UploadOutcome planted = upload("user-1", "photo.png", png);
        // Private type, public bytes: the mismatch the guard exists for.
        planted.media().setType(MediaType.CERTIFICATE);
        repo.save(planted.media());

        MediaException failure = assertThrows(MediaException.class,
                () -> upload("user-1", "photo.png", png));

        assertEquals("MEDIA_DUPLICATE_VISIBILITY_MISMATCH", failure.getCode());
        assertEquals(planted.media().getId().toString(), failure.getDetails().get("existingMediaId"));
        assertEquals(MediaType.CERTIFICATE, repo.data.get(planted.media().getId()).getType(),
                "the existing media keeps its visibility");
    }

    // ---- 5. Existing media whose file disappeared ---------------------------

    @Test
    void existingMediaWithAMissingFileIsRepairedAtTheSameKey() throws Exception {
        byte[] png = image();
        UploadOutcome first = upload("user-1", "photo.png", png);
        String originalKey = first.media().getStorageKey();
        // Reproduce the real incident: the row stays READY, the bytes are gone.
        storage.data.remove(originalKey);
        storage.data.remove(first.media().getThumbnailKey());
        repo.data.get(first.media().getId()).readyWithoutThumbnail("thumbnail lost", null);
        long quotaAfterFirst = usedToday("user-1");

        UploadOutcome repaired = upload("user-1", "photo.png", png);

        assertFalse(repaired.created(), "a repair is not a creation");
        assertEquals(first.media().getId(), repaired.media().getId());
        assertEquals(originalKey, repaired.media().getStorageKey(), "rewritten at the same key");
        assertArrayEquals(png, storage.data.get(originalKey), "the bytes are back");
        assertEquals(ThumbnailStatus.READY, repaired.media().getThumbnailStatus(), "thumbnail regenerated");
        assertNotNull(storage.data.get(repaired.media().getThumbnailKey()));
        assertEquals(quotaAfterFirst, usedToday("user-1"), "a repair is not charged");
    }

    // ---- 6. Soft-deleted media ---------------------------------------------

    /**
     * The partial unique index {@code uk_media_owner_checksum_active ... WHERE
     * status <> 'DELETED'} lets a deleted media coexist with a new one, so no
     * migration is needed for this case.
     */
    @Test
    void aSoftDeletedMediaDoesNotBlockANewUpload() throws Exception {
        byte[] png = image();
        UploadOutcome first = upload("user-1", "photo.png", png);
        repo.data.get(first.media().getId()).delete();

        UploadOutcome again = upload("user-1", "photo.png", png);

        assertTrue(again.created(), "a deleted media is neither reused nor repaired");
        assertNotEquals(first.media().getId(), again.media().getId());
        assertEquals(MediaStatus.DELETED, repo.data.get(first.media().getId()).getStatus());
    }

    // ---- helpers ------------------------------------------------------------

    private UploadOutcome upload(String owner, String filename, byte[] bytes) {
        return service.uploadWithOutcome(owner, filename, "image/png", bytes,
                null, null, null, "corr", null, false, null, null, null, null, null, null);
    }

    /**
     * Reads the daily bucket straight from the quota store. The key format
     * mirrors {@code MediaQuotaService.bucketKey}, which is private: asserting
     * on the stored bytes is what proves a reuse is not charged.
     */
    private long usedToday(String owner) {
        String key = String.format(java.util.Locale.ROOT, "quota:%s:%s:%s",
                owner, MediaType.IMAGE.name(), java.time.LocalDate.now(java.time.ZoneOffset.UTC));
        return quotaRepo.sumBytesForBucket(key);
    }

    private static byte[] image() throws Exception {
        BufferedImage canvas = new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(canvas, "png", out);
        return out.toByteArray();
    }

    static class MemoryRepository implements MediaRepository {
        final Map<UUID, MediaAsset> data = new HashMap<>();
        public MediaAsset save(MediaAsset m) { data.put(m.getId(), m); return m; }
        public Optional<MediaAsset> findById(UUID id) { return Optional.ofNullable(data.get(id)); }
        public boolean existsByChecksumAndOwnerId(String c, String o) {
            return findActiveByChecksumAndOwnerId(c, o).isPresent();
        }
        public Optional<MediaAsset> findActiveByChecksumAndOwnerId(String c, String o) {
            return data.values().stream()
                    .filter(m -> m.getChecksum().equals(c) && m.getOwnerId().equals(o)
                            && m.getStatus() != MediaStatus.DELETED)
                    .findFirst();
        }
        public List<MediaAsset> findWithFailedThumbnail(MediaType type, int limit) {
            return stranded(type, ThumbnailStatus.FAILED, limit);
        }
        /** C3 M2.5. Les medias restes en PENDING, que le rattrapage reprend aussi. */
        public List<MediaAsset> findWithPendingThumbnail(MediaType type, int limit) {
            return stranded(type, ThumbnailStatus.PENDING, limit);
        }
        /** C4 T1. Les miniatures enregistrees sous une cle que le magasin ne sert pas. */
        public List<MediaAsset> findWithUnservableThumbnail(MediaType type, String prefix, int limit) {
            return data.values().stream()
                    .filter(m -> m.getType() == type)
                    .filter(m -> m.getStatus() == MediaStatus.READY)
                    .filter(m -> m.getThumbnailKey() != null && !m.getThumbnailKey().startsWith(prefix))
                    .limit(Math.max(1, limit)).toList();
        }
        private List<MediaAsset> stranded(MediaType type, ThumbnailStatus thumbnail, int limit) {
            return data.values().stream()
                    .filter(m -> m.getType() == type)
                    .filter(m -> m.getThumbnailStatus() == thumbnail)
                    .filter(m -> m.getStatus() == MediaStatus.READY)
                    .limit(Math.max(1, limit)).toList();
        }
    }

    /** Counts writes, so a test can assert that a reuse touches no storage. */
    static class MemoryStorage implements ObjectStoragePort {
        final Map<String, byte[]> data = new HashMap<>();
        int writes;
        public String store(String k, InputStream i, long l, String c) {
            try { data.put(k, i.readAllBytes()); writes++; return k; }
            catch (Exception e) { throw new RuntimeException(e); }
        }
        public StoredObject open(String k) {
            byte[] bytes = data.get(k);
            if (bytes == null) throw new MediaException("MEDIA_NOT_FOUND", "Media not found");
            return new StoredObject(new ByteArrayInputStream(bytes), bytes.length, "application/octet-stream");
        }
        public void delete(String k) { data.remove(k); }
        public boolean exists(String k) { return k != null && data.containsKey(k); }
        public void overwrite(String k, InputStream i, long l, String c) { store(k, i, l, c); }
    }
}
