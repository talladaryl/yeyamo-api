package com.yeyamo_mobile.api.media_service.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.yeyamo_mobile.api.media_service.application.MediaApplicationService.UploadOutcome;
import com.yeyamo_mobile.api.media_service.application.thumbnail.ImageThumbnailStrategy;
import com.yeyamo_mobile.api.media_service.application.thumbnail.ThumbnailStrategy;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
import com.yeyamo_mobile.api.media_service.domain.model.ThumbnailStatus;
import com.yeyamo_mobile.api.media_service.infrastructure.persistence.InMemoryMediaQuotaRepository;

/**
 * C3 M2.4 : une vidéo part vers R2 <strong>en flux</strong>, depuis un fichier,
 * sans que ses octets traversent le tas.
 *
 * <p>Ce que ces tests tiennent vraiment :</p>
 * <ul>
 *   <li>le chemin « depuis un fichier » produit <strong>exactement</strong> ce que
 *       produisait le chemin « depuis un tableau » — mêmes octets stockés, même
 *       empreinte, donc même déduplication ;</li>
 *   <li>une vidéo ne lit jamais son contenu en entier : la source refuse de le
 *       rendre et le test échouerait si un chemin le demandait ;</li>
 *   <li>une vidéo déjà envoyée depuis la mémoire est reconnue quand elle revient
 *       depuis un fichier, ce qui est la garantie de non-régression du contrat.</li>
 * </ul>
 */
class VideoUploadStreamingTests {

    /** Un en-tête MP4 valide, suivi d'un corps assez long pour être lu par blocs. */
    private static byte[] video(int bytes) {
        byte[] content = new byte[Math.max(16, bytes)];
        byte[] header = {0, 0, 0, 20, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 0};
        System.arraycopy(header, 0, content, 0, header.length);
        for (int index = header.length; index < content.length; index++) {
            content[index] = (byte) (index % 251);
        }
        return content;
    }

    private final MediaUploadIdempotenceTests.MemoryRepository repo =
            new MediaUploadIdempotenceTests.MemoryRepository();
    private final MediaUploadIdempotenceTests.MemoryStorage storage =
            new MediaUploadIdempotenceTests.MemoryStorage();
    private final List<String> events = new ArrayList<>();
    private final MediaQuotaService quota = new MediaQuotaService(new InMemoryMediaQuotaRepository(),
            52428800L, 524288000L, 26214400L, 26214400L, 104857600L, 52428800L, 262144000L, 1073741824L);

    private MediaApplicationService service() {
        return new MediaApplicationService(repo, storage,
                (event, media, correlation, owner) -> events.add(event),
                new MediaContentPolicy(100_000, 10_000_000),
                List.of(new ImageThumbnailStrategy(100, 100), refusingVideoStrategy()),
                quota, new AudioTranscodingService(false, "ffmpeg", 60L), true, task -> { });
    }

    /**
     * Une fabrique de vignette vidéo qui échoue si on l'appelle.
     *
     * <p>C'est elle qui tient la promesse mémoire : la seule façon d'avoir besoin
     * de tous les octets d'une vidéo est de fabriquer sa vignette en ligne. Si un
     * changement futur la rendait synchrone, ce test le dirait.</p>
     */
    private ThumbnailStrategy refusingVideoStrategy() {
        return new ThumbnailStrategy() {
            public boolean supports(MediaType type) { return type == MediaType.VIDEO; }
            public Thumbnail generate(byte[] bytes, String contentType) {
                throw new AssertionError("Une vidéo ne doit pas lire ses octets en entier dans la requête d'envoi");
            }
        };
    }

    // ---- 1. Fichier et mémoire donnent le même résultat ---------------------

    @Test
    @DisplayName("Une vidéo envoyée depuis un fichier stocke les mêmes octets et la même empreinte qu'en mémoire")
    void aFileBackedUploadMatchesAnInMemoryOne(@TempDir Path directory) throws IOException {
        byte[] content = video(64_000);

        UploadOutcome fromMemory = service().uploadWithOutcome("owner-memory", "clip.mp4", "video/mp4",
                content, null, null, null, "c1", null, false, null, null, null, null, null, null);

        Path file = directory.resolve("content.bin");
        Files.write(file, content);
        UploadOutcome fromDisk = service().uploadPayloadWithOutcome("owner-disk", "clip.mp4", "video/mp4",
                MediaPayload.of(file.toFile()), null, null, null, "c2", null, false, null, null, null, null, null, null);

        assertEquals(fromMemory.media().getChecksum(), fromDisk.media().getChecksum(),
                "L'empreinte doit être identique, sinon la déduplication casse");
        assertEquals(content.length, fromDisk.media().getSizeBytes());
        assertArrayEquals(content, storage.data.get(fromDisk.media().getStorageKey()),
                "Les octets stockés doivent être ceux du fichier, à l'octet près");
        assertEquals(ThumbnailStatus.PENDING, fromDisk.media().getThumbnailStatus());
        assertTrue(fromDisk.created());
    }

    // ---- 2. La déduplication traverse les deux provenances ------------------

    @Test
    @DisplayName("Une vidéo déjà envoyée en mémoire est reconnue quand elle revient depuis un fichier")
    void theSameVideoIsDeduplicatedAcrossBothSources(@TempDir Path directory) throws IOException {
        byte[] content = video(20_000);
        MediaApplicationService service = service();

        UploadOutcome first = service.uploadWithOutcome("owner-1", "clip.mp4", "video/mp4",
                content, null, null, null, "c1", null, false, null, null, null, null, null, null);
        assertTrue(first.created());
        int writesAfterFirst = storage.writes;

        Path file = directory.resolve("again.bin");
        Files.write(file, content);
        UploadOutcome second = service.uploadPayloadWithOutcome("owner-1", "clip.mp4", "video/mp4",
                MediaPayload.of(file.toFile()), null, null, null, "c2", null, false, null, null, null, null, null, null);

        assertFalse(second.created(), "Le même propriétaire et la même empreinte : rien n'est créé");
        assertEquals(first.media().getId(), second.media().getId());
        assertEquals(writesAfterFirst, storage.writes, "Aucun octet ne doit être réécrit");
    }

    // ---- 3. La source sur disque, isolément --------------------------------

    @Test
    @DisplayName("La source sur disque donne la taille et l'en-tête sans lire le fichier entier")
    void anOnDiskPayloadReadsOnlyWhatIsAsked(@TempDir Path directory) throws IOException {
        byte[] content = video(5_000);
        Path file = directory.resolve("content.bin");
        Files.write(file, content);
        MediaPayload payload = MediaPayload.of(file.toFile());

        assertEquals(content.length, payload.size());
        assertEquals(16, payload.head(16).length);
        assertArrayEquals(java.util.Arrays.copyOf(content, 16), payload.head(16));
        try (InputStream in = payload.open()) {
            assertArrayEquals(content, in.readAllBytes(), "Le flux doit rendre le fichier entier, depuis le début");
        }
        // Deux ouvertures successives repartent bien du début : l'empreinte puis le
        // stockage lisent la même source l'un après l'autre.
        try (InputStream in = payload.open()) {
            assertArrayEquals(content, in.readAllBytes());
        }
    }

    @Test
    @DisplayName("Un en-tête plus court que demandé est rendu tel quel, sans remplissage")
    void aShortFileYieldsAShortHead(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("tiny.bin");
        Files.write(file, new byte[]{1, 2, 3});
        assertEquals(3, MediaPayload.of(file.toFile()).head(16).length);
    }

    // ---- 4. Le fichier temporaire du contrôleur ----------------------------

    @Test
    @DisplayName("Un fichier supprimé derrière le dos de la source ne produit pas d'erreur silencieuse")
    void aMissingFileFailsLoudly(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("gone.bin");
        Files.write(file, video(100));
        MediaPayload payload = MediaPayload.of(file.toFile());
        Files.delete(file);
        assertEquals(0, payload.size(), "Un fichier absent a une taille nulle");
        assertThrowsUnchecked(payload);
    }

    private void assertThrowsUnchecked(MediaPayload payload) {
        try (InputStream ignored = payload.open()) {
            throw new AssertionError("L'ouverture d'un fichier absent doit échouer");
        } catch (java.io.UncheckedIOException expected) {
            assertNotEquals(null, expected.getMessage());
        } catch (IOException unexpected) {
            throw new AssertionError(unexpected);
        }
    }

    @Test
    @DisplayName("La source en mémoire et la source sur disque sont interchangeables")
    void bothSourcesSatisfyTheSameContract(@TempDir Path directory) throws IOException {
        byte[] content = video(1_024);
        Path file = directory.resolve("content.bin");
        Files.write(file, content);
        MediaPayload memory = MediaPayload.of(content);
        MediaPayload disk = MediaPayload.of(file.toFile());

        assertEquals(memory.size(), disk.size());
        assertArrayEquals(memory.head(16), disk.head(16));
        assertArrayEquals(memory.all(), disk.all());
        assertSame(content, memory.all(), "La source en mémoire ne recopie rien");
        File backing = ((MediaPayload.OnDisk) disk).file();
        assertTrue(backing.exists());
    }
}
