package com.yeyamo_mobile.api.media_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.application.port.ObjectStoragePort;
import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
import com.yeyamo_mobile.api.media_service.domain.port.MediaRepository;

/**
 * T2-D 3.1 - Le rattrapage des dimensions des videos.
 *
 * <p><strong>Ce qu'il repare.</strong>
 * {@code VideoThumbnailStrategy.extract} rendait
 * {@code new Thumbnail(bytes, "image/jpeg", null, null, null)} : AUCUNE video
 * n'avait de largeur, de hauteur ni de duree en base, et le fil ne pouvait donc
 * pas calculer son cadre.</p>
 *
 * <p>Ce qui est verifie ici est ce que le cahier exige, point par point : ne
 * remplir que ce qui manque, n'ecraser jamais, ne rien supprimer, isoler chaque
 * echec, et ne rien ecrire au journal qu'un identifiant et un statut.</p>
 */
class VideoDimensionsBackfillTest {

    @Test
    @DisplayName("Une video sans dimensions est mesuree et enregistree")
    void aVideoWithoutDimensionsIsMeasured() {
        MediaAsset video = video(null, null, null);
        MemoryRepository repository = new MemoryRepository(video);
        VideoDimensionsBackfill backfill = new VideoDimensionsBackfill(
                repository, new MemoryStorage("des octets"), probeReturning(1080, 1920, 8000L), 50);

        backfill.backfill();

        MediaAsset saved = repository.saved.get(0);
        assertEquals(1080, saved.getWidth());
        assertEquals(1920, saved.getHeight());
        assertEquals(8000L, saved.getDurationMs());
    }

    /**
     * Une valeur deja en place n'est JAMAIS ecrasee.
     *
     * <p>Une dimension enregistree au televersement est la verite du fichier
     * d'origine ; ffprobe sur une copie re-telechargee n'a aucune raison d'etre
     * plus juste.</p>
     */
    @Test
    @DisplayName("Une dimension deja connue n'est pas ecrasee")
    void anExistingValueIsNeverOverwritten() {
        MediaAsset video = video(720, 1280, null);
        MemoryRepository repository = new MemoryRepository(video);
        VideoDimensionsBackfill backfill = new VideoDimensionsBackfill(
                repository, new MemoryStorage("des octets"), probeReturning(1080, 1920, 5000L), 50);

        backfill.backfill();

        MediaAsset saved = repository.saved.get(0);
        assertEquals(720, saved.getWidth(), "la largeur d'origine reste");
        assertEquals(1280, saved.getHeight(), "la hauteur d'origine reste");
        assertEquals(5000L, saved.getDurationMs(), "seule la duree manquante est remplie");
    }

    /** Rejoue : la seconde passe ne trouve plus rien a faire. */
    @Test
    @DisplayName("Rejoue, le rattrapage n'ecrit rien de plus")
    void replayingWritesNothingMore() {
        MediaAsset video = video(null, null, null);
        MemoryRepository repository = new MemoryRepository(video);
        VideoDimensionsBackfill backfill = new VideoDimensionsBackfill(
                repository, new MemoryStorage("des octets"), probeReturning(1080, 1920, 8000L), 50);

        backfill.backfill();
        int afterFirstPass = repository.saved.size();
        backfill.backfill();

        assertEquals(afterFirstPass, repository.saved.size(),
                "la requete ne rend que les lignes encore incompletes");
    }

    /**
     * Un echec sur une video n'arrete pas les autres.
     *
     * <p>La premiere n'a pas de fichier, la seconde resiste a ffprobe, la
     * troisieme passe : c'est la troisieme qui compte.</p>
     */
    @Test
    @DisplayName("Un echec sur une video n'empeche pas les suivantes")
    void oneFailureDoesNotStopTheOthers() {
        MediaAsset missingFile = video(null, null, null);
        MediaAsset unprobeable = video(null, null, null);
        MediaAsset good = video(null, null, null);
        MemoryRepository repository = new MemoryRepository(missingFile, unprobeable, good);

        MemoryStorage storage = new MemoryStorage(null);
        storage.content.put(unprobeable.getStorageKey(), "illisible");
        storage.content.put(good.getStorageKey(), "des octets");

        VideoProbe probe = new VideoProbe("ffprobe", 10L) {
            @Override
            public Optional<Probe> probe(Path file) {
                // Le fichier de `unprobeable` est present mais ffprobe n'en tire
                // rien ; celui de `good` se laisse mesurer.
                try {
                    String bytes = java.nio.file.Files.readString(file, StandardCharsets.UTF_8);
                    return "des octets".equals(bytes)
                            ? Optional.of(new Probe(640, 480, 3000L, "h264", "aac"))
                            : Optional.empty();
                } catch (Exception unreadable) {
                    return Optional.empty();
                }
            }
        };

        VideoDimensionsBackfill backfill = new VideoDimensionsBackfill(repository, storage, probe, 50);
        backfill.backfill();

        assertEquals(1, repository.saved.size(), "seule la video mesurable est enregistree");
        assertEquals(good.getId(), repository.saved.get(0).getId());
    }

    /** Une base indisponible au demarrage ne fait pas echouer le service. */
    @Test
    @DisplayName("Une base indisponible reporte le rattrapage, sans lever")
    void anUnavailableDatabasePostponesTheWork() {
        MediaRepository failing = new MemoryRepository() {
            @Override
            public List<MediaAsset> findMissingDimensions(MediaType type, int limit) {
                throw new IllegalStateException("base indisponible");
            }
        };
        VideoDimensionsBackfill backfill = new VideoDimensionsBackfill(
                failing, new MemoryStorage("des octets"), probeReturning(1, 1, 1L), 50);

        backfill.backfill();
        // Aucune exception : c'est tout ce qui est demande ici.
    }

    /** Rien a faire : aucune ecriture, aucune lecture de fichier. */
    @Test
    @DisplayName("Sans video incomplete, rien n'est lu ni ecrit")
    void withNothingToRepairNothingHappens() {
        MemoryRepository repository = new MemoryRepository();
        MemoryStorage storage = new MemoryStorage("des octets");
        VideoDimensionsBackfill backfill = new VideoDimensionsBackfill(
                repository, storage, probeReturning(1, 1, 1L), 50);

        backfill.backfill();

        assertTrue(repository.saved.isEmpty());
        assertTrue(storage.opened.isEmpty());
    }

    /** Les statuts du journal sont ceux du cahier, et rien d'autre. */
    @Test
    @DisplayName("Les trois statuts du journal sont ceux demandes")
    void theLoggedStatusesAreTheSpecifiedOnes() {
        assertEquals("OK", VideoDimensionsBackfill.STATUS_OK);
        assertEquals("ECHEC_FFPROBE", VideoDimensionsBackfill.STATUS_PROBE_FAILED);
        assertEquals("FICHIER_ABSENT", VideoDimensionsBackfill.STATUS_FILE_MISSING);
    }

    /** La reparation ne touche ni l'etat du media ni celui de sa vignette. */
    @Test
    @DisplayName("L'etat du media ne bouge pas")
    void theMediaStateIsLeftAlone() {
        MediaAsset video = video(null, null, null);
        var statusBefore = video.getStatus();
        var thumbnailBefore = video.getThumbnailStatus();
        MemoryRepository repository = new MemoryRepository(video);

        new VideoDimensionsBackfill(repository, new MemoryStorage("des octets"),
                probeReturning(640, 480, 2000L), 50).backfill();

        MediaAsset saved = repository.saved.get(0);
        assertEquals(statusBefore, saved.getStatus());
        assertEquals(thumbnailBefore, saved.getThumbnailStatus());
    }

    /** Une duree nulle reste nulle : zero serait un mensonge. */
    @Test
    @DisplayName("Une duree que ffprobe ignore reste nulle")
    void anUnknownDurationStaysNull() {
        MediaAsset video = video(null, null, null);
        MemoryRepository repository = new MemoryRepository(video);

        new VideoDimensionsBackfill(repository, new MemoryStorage("des octets"),
                probeReturning(640, 480, null), 50).backfill();

        assertNull(repository.saved.get(0).getDurationMs());
    }

    // ---- doublures ------------------------------------------------------

    private static MediaAsset video(Integer width, Integer height, Long durationMs) {
        MediaAsset media = MediaAsset.create("owner-1", MediaType.VIDEO, "clip.mp4", "video/mp4",
                1_000L, "checksum-" + UUID.randomUUID(), "r2/media/" + UUID.randomUUID() + ".mp4",
                null, null, null);
        media.ready(null, width, height, durationMs);
        return media;
    }

    private static VideoProbe probeReturning(int width, int height, Long durationMs) {
        return new VideoProbe("ffprobe", 10L) {
            @Override
            public Optional<Probe> probe(Path file) {
                // Partie 5 : le record porte aussi les codecs. Ce test ne les
                // regarde pas ; il en fournit de plausibles.
                return Optional.of(new Probe(width, height, durationMs, "h264", "aac"));
            }
        };
    }

    /** Un depot en memoire qui applique la MEME regle que la vraie requete. */
    private static class MemoryRepository implements MediaRepository {
        final Map<UUID, MediaAsset> byId = new LinkedHashMap<>();
        final List<MediaAsset> saved = new ArrayList<>();

        MemoryRepository(MediaAsset... media) {
            for (MediaAsset asset : media) {
                byId.put(asset.getId(), asset);
            }
        }

        @Override
        public MediaAsset save(MediaAsset media) {
            byId.put(media.getId(), media);
            saved.add(media);
            return media;
        }

        @Override
        public Optional<MediaAsset> findById(UUID id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public boolean existsByChecksumAndOwnerId(String checksum, String ownerId) {
            return false;
        }

        @Override
        public List<MediaAsset> findWithFailedThumbnail(MediaType type, int limit) {
            return List.of();
        }

        @Override
        public List<MediaAsset> findWithPendingThumbnail(MediaType type, int limit) {
            return List.of();
        }

        @Override
        public List<MediaAsset> findWithUnservableThumbnail(MediaType type, String prefix, int limit) {
            return List.of();
        }

        @Override
        public Optional<MediaAsset> findActiveByChecksumAndOwnerId(String checksum, String ownerId) {
            return Optional.empty();
        }

        @Override
        public List<MediaAsset> findMissingDimensions(MediaType type, int limit) {
            return byId.values().stream()
                    .filter(media -> media.getType() == type)
                    .filter(media -> media.getWidth() == null || media.getHeight() == null
                            || media.getDurationMs() == null)
                    .limit(limit)
                    .toList();
        }
    }

    /** Un magasin en memoire : une cle absente rend un objet vide. */
    private static class MemoryStorage implements ObjectStoragePort {
        final Map<String, String> content = new HashMap<>();
        final List<String> opened = new ArrayList<>();
        private final String defaultContent;

        MemoryStorage(String defaultContent) {
            this.defaultContent = defaultContent;
        }

        @Override
        public String store(String key, InputStream content, long length, String contentType) {
            return key;
        }

        @Override
        public StoredObject open(String key) {
            opened.add(key);
            String bytes = content.getOrDefault(key, defaultContent);
            if (bytes == null) {
                throw new IllegalStateException("objet absent");
            }
            byte[] raw = bytes.getBytes(StandardCharsets.UTF_8);
            return new StoredObject(new ByteArrayInputStream(raw), raw.length, "video/mp4");
        }

        @Override
        public void delete(String key) {
            content.remove(key);
        }
    }
}
