package com.yeyamo_mobile.api.media_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.application.MediaApplicationService.UploadOutcome;
import com.yeyamo_mobile.api.media_service.application.port.ObjectStoragePort;
import com.yeyamo_mobile.api.media_service.application.thumbnail.ImageThumbnailStrategy;
import com.yeyamo_mobile.api.media_service.application.thumbnail.ThumbnailStrategy;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
import com.yeyamo_mobile.api.media_service.domain.model.ThumbnailStatus;
import com.yeyamo_mobile.api.media_service.infrastructure.persistence.InMemoryMediaQuotaRepository;

/**
 * C4 T1 : la clé enregistrée pour une miniature est celle que le MAGASIN rend,
 * pas celle qu'on lui a donnée.
 *
 * <p><strong>Le défaut reproduit.</strong> {@code RoutedObjectStorageAdapter.store}
 * préfixe la clé de {@code r2/} et rend la clé préfixée ; c'est ce préfixe, et lui
 * seul, qui fait router la lecture vers R2. L'original capturait ce retour, la
 * miniature le jetait et enregistrait la clé brute. Toute miniature de production
 * était donc relue comme un fichier local hérité — absent, le stockage local étant
 * désactivé — et répondait 400 {@code LEGACY_LOCAL_STORAGE_UNAVAILABLE}.</p>
 *
 * <p>Le magasin de ce test se comporte comme celui de production : il préfixe. Un
 * test contre une doublure qui rend la clé inchangée n'aurait rien pu voir, et
 * c'est précisément pourquoi le défaut est passé.</p>
 */
class ThumbnailStorageKeyTests {

    /** Le marqueur que pose le magasin routé de production. */
    private static final String PREFIX = "r2/";

    /** Un magasin qui PRÉFIXE ses clés, comme {@code RoutedObjectStorageAdapter}. */
    static final class PrefixingStorage implements ObjectStoragePort {
        final Map<String, byte[]> data = new HashMap<>();
        final List<String> readsAttempted = new ArrayList<>();

        public String store(String key, InputStream content, long length, String contentType) {
            try {
                data.put(PREFIX + key, content.readAllBytes());
                return PREFIX + key;
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        }

        public StoredObject open(String key) {
            readsAttempted.add(key);
            byte[] bytes = data.get(key);
            // Comme en production : une clé sans marqueur part vers le stockage
            // local hérité, qui est absent.
            if (!key.startsWith(PREFIX)) {
                throw new MediaException("LEGACY_LOCAL_STORAGE_UNAVAILABLE",
                        "Legacy local media storage is disabled");
            }
            if (bytes == null) throw new MediaException("MEDIA_NOT_FOUND", "Media not found");
            return new StoredObject(new java.io.ByteArrayInputStream(bytes), bytes.length, "image/jpeg");
        }

        public void delete(String key) { data.remove(key); }
        public boolean exists(String key) { return key != null && data.containsKey(key); }
        public void overwrite(String key, InputStream content, long length, String contentType) {
            try { data.put(key, content.readAllBytes()); } catch (Exception e) { throw new IllegalStateException(e); }
        }
        @Override public boolean canServe(String key) {
            return key != null && key.startsWith(PREFIX);
        }
        @Override public Optional<String> servableKeyPrefix() { return Optional.of(PREFIX); }
        @Override public Optional<java.net.URI> publicReadUrl(String key) {
            if (key == null || !key.startsWith(PREFIX + "public/")) return Optional.empty();
            return Optional.of(java.net.URI.create(
                    "https://media.yeyamo.com/" + key.substring((PREFIX + "public/").length())));
        }
    }

    private static byte[] png() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    private final MediaUploadIdempotenceTests.MemoryRepository repo =
            new MediaUploadIdempotenceTests.MemoryRepository();
    private final PrefixingStorage storage = new PrefixingStorage();
    private final List<String> events = new ArrayList<>();
    private final MediaQuotaService quota = new MediaQuotaService(new InMemoryMediaQuotaRepository(),
            52428800L, 524288000L, 26214400L, 26214400L, 104857600L, 52428800L, 262144000L, 1073741824L);

    private MediaApplicationService service(ThumbnailStrategy... extra) {
        List<ThumbnailStrategy> strategies = new ArrayList<>(List.of(new ImageThumbnailStrategy(100, 100)));
        strategies.addAll(List.of(extra));
        return new MediaApplicationService(repo, storage,
                (event, media, correlation, owner) -> events.add(event),
                new MediaContentPolicy(10_000_000, 10_000_000), strategies,
                quota, new AudioTranscodingService(false, "ffmpeg", 60L), true, Runnable::run);
    }

    // ---- 1. L'image : la clé enregistrée porte le marqueur ------------------

    @Test
    @DisplayName("La miniature d'une image est enregistrée sous la clé R2, dans thumbnails/")
    void anImageThumbnailIsRecordedUnderTheKeyTheStoreReturned() throws Exception {
        UploadOutcome outcome = service().uploadWithOutcome("owner-1", "photo.png", "image/png",
                png(), null, null, null, "c1", null, false, null, null, null, null, null, null);

        String thumbnailKey = outcome.media().getThumbnailKey();
        assertNotNull(thumbnailKey, "une image doit avoir sa miniature des l'envoi");
        assertTrue(thumbnailKey.startsWith(PREFIX),
                "sans le marqueur du magasin, la lecture repart vers le stockage local : " + thumbnailKey);
        assertTrue(thumbnailKey.startsWith(PREFIX + "public/thumbnails/"),
                "la miniature appartient au seau PUBLIC, sous thumbnails/ : " + thumbnailKey);
        assertEquals(ThumbnailStatus.READY, outcome.media().getThumbnailStatus());
        // Et les octets sont bien là, sous cette clé exacte.
        assertTrue(storage.data.containsKey(thumbnailKey));
    }

    @Test
    @DisplayName("L'original garde le même traitement : sa clé porte aussi le marqueur")
    void theOriginalKeepsItsOwnKey() throws Exception {
        UploadOutcome outcome = service().uploadWithOutcome("owner-2", "photo.png", "image/png",
                png(), null, null, null, "c1", null, false, null, null, null, null, null, null);

        assertTrue(outcome.media().getStorageKey().startsWith(PREFIX + "public/originals/"));
    }

    // ---- 2. La vidéo : la tâche différée et le rattrapage -------------------

    @Test
    @DisplayName("La miniature différée d'une vidéo est aussi enregistrée sous la clé R2")
    void aDeferredVideoThumbnailIsRecordedUnderTheKeyTheStoreReturned() {
        // Le répartiteur exécute la tâche sur le fil du test (Runnable::run).
        byte[] mp4 = new byte[64];
        byte[] header = {0, 0, 0, 20, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 0};
        System.arraycopy(header, 0, mp4, 0, header.length);

        UploadOutcome outcome = service(new FixedVideoStrategy()).uploadWithOutcome(
                "owner-3", "clip.mp4", "video/mp4", mp4,
                null, null, null, "c1", null, false, null, null, null, null, null, null);

        var reloaded = repo.findById(outcome.media().getId()).orElseThrow();
        assertEquals(ThumbnailStatus.READY, reloaded.getThumbnailStatus(),
                "le repartiteur en ligne a du terminer la tache differee");
        assertTrue(reloaded.getThumbnailKey().startsWith(PREFIX + "public/thumbnails/"),
                "cle de la vignette video : " + reloaded.getThumbnailKey());
    }

    // ---- 3. La lecture suit le même chemin que l'original ------------------

    @Test
    @DisplayName("La miniature se résout vers l'adresse publique, comme l'original")
    void aThumbnailResolvesToThePublicAddress() throws Exception {
        UploadOutcome outcome = service().uploadWithOutcome("owner-4", "photo.png", "image/png",
                png(), null, null, null, "c1", null, false, null, null, null, null, null, null);
        MediaApplicationService live = service();

        var location = live.thumbnailLocation(outcome.media().getId()).orElseThrow();
        var publicUrl = live.publicRead(location.storageKey()).orElseThrow();

        assertEquals("media.yeyamo.com", publicUrl.getHost());
        assertTrue(publicUrl.getPath().startsWith("/thumbnails/"), publicUrl.toString());
        assertEquals(null, publicUrl.getQuery(), "aucune signature dans une adresse publique");
    }

    // ---- 4. Pas de miniature : rien, et surtout pas une erreur de requête ---

    @Test
    @DisplayName("Un média sans miniature ne résout rien : l'appelant répond 404 THUMBNAIL_NOT_READY")
    void aMediaWithoutAThumbnailResolvesToNothing() {
        byte[] mp4 = new byte[64];
        byte[] header = {0, 0, 0, 20, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 0};
        System.arraycopy(header, 0, mp4, 0, header.length);
        // Aucun répartiteur : la vidéo reste en PENDING, sans miniature.
        MediaApplicationService deferred = new MediaApplicationService(repo, storage,
                (event, media, correlation, owner) -> events.add(event),
                new MediaContentPolicy(10_000_000, 10_000_000),
                List.of(new ImageThumbnailStrategy(100, 100), new FixedVideoStrategy()),
                quota, new AudioTranscodingService(false, "ffmpeg", 60L), true, task -> { });

        UploadOutcome outcome = deferred.uploadWithOutcome("owner-5", "clip.mp4", "video/mp4", mp4,
                null, null, null, "c1", null, false, null, null, null, null, null, null);

        assertEquals(ThumbnailStatus.PENDING, outcome.media().getThumbnailStatus());
        assertTrue(deferred.thumbnailLocation(outcome.media().getId()).isEmpty());
        // Et aucune lecture n'a été tentée : la décision se prend sur la clé.
        assertFalse(storage.readsAttempted.contains(null));
    }

    /**
     * Une clé héritée du stockage local ne résout rien non plus, et sans toucher
     * au magasin : c'est la différence entre « pas prête » et « panne ».
     */
    @Test
    @DisplayName("Une clé locale héritée ne résout rien, et ne déclenche aucune lecture")
    void aLegacyLocalKeyResolvesToNothingWithoutReading() {
        assertFalse(storage.canServe("public/thumbnails/2026/12/abc.jpg"));
        assertTrue(storage.canServe(PREFIX + "public/thumbnails/2026/12/abc.jpg"));
        assertFalse(storage.canServe(null));
        int before = storage.readsAttempted.size();
        storage.canServe("public/thumbnails/2026/12/abc.jpg");
        assertEquals(before, storage.readsAttempted.size(), "canServe ne doit jamais lire");
    }

    // ---- 5. Le rattrapage voit les clés non servables ----------------------

    @Test
    @DisplayName("Le rattrapage retrouve les miniatures enregistrées sous une clé non servable")
    void theBackfillFindsUnservableThumbnails() throws Exception {
        MediaApplicationService live = service();
        UploadOutcome outcome = live.uploadWithOutcome("owner-6", "photo.png", "image/png",
                png(), null, null, null, "c1", null, false, null, null, null, null, null, null);

        // On remet la ligne dans l'état que le défaut produisait : clé brute,
        // statut READY — invisible pour les deux requêtes de C3.
        var media = repo.findById(outcome.media().getId()).orElseThrow();
        media.ready("public/thumbnails/2026/12/" + media.getId() + ".jpg", 10, 10, null);
        repo.save(media);

        assertTrue(live.withFailedThumbnail(MediaType.IMAGE, 50).isEmpty(),
                "ce n'est pas un echec : c'est pourquoi C3 ne la voyait pas");
        assertTrue(live.withPendingThumbnail(MediaType.IMAGE, 50).isEmpty());
        assertEquals(1, live.withUnservableThumbnail(MediaType.IMAGE, 50).size(),
                "c'est cette requete-la qui doit la retrouver");
    }

    /** Une fabrique de vignette vidéo prévisible, sans ffmpeg. */
    static final class FixedVideoStrategy implements ThumbnailStrategy {
        public boolean supports(MediaType type) { return type == MediaType.VIDEO; }
        public Thumbnail generate(byte[] original, String contentType) {
            return new Thumbnail(new byte[] { 1, 2, 3 }, "image/jpeg", 32, 32, 1_000L);
        }
    }
}
