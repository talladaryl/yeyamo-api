package com.yeyamo_mobile.api.media_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.application.MediaApplicationService.UploadOutcome;
import com.yeyamo_mobile.api.media_service.application.port.ObjectStoragePort;
import com.yeyamo_mobile.api.media_service.application.thumbnail.ImageThumbnailStrategy;
import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
import com.yeyamo_mobile.api.media_service.domain.model.MediaUsageType;
import com.yeyamo_mobile.api.media_service.domain.port.MediaRepository;
import com.yeyamo_mobile.api.media_service.infrastructure.persistence.InMemoryMediaQuotaRepository;

/**
 * AP 1.1 - Ce qui ARRIVE au stockage ne porte aucune metadonnee.
 *
 * <p><strong>Ce que faisait le chemin d'envoi.</strong>
 * {@code MediaApplicationService:196} ecrivait les octets ORIGINAUX, tels que le
 * client les avait envoyes. {@code ExifOrientation} ne LIT la balise
 * d'orientation que pour dimensionner la vignette -- « Rien d'autre n'est decode
 * -- ni vignette EXIF, ni GPS, ni fabricant », dit son propre commentaire. La
 * position GPS, le modele d'appareil et la date de prise de vue partaient donc
 * dans R2, et {@code GET /api/v1/media/{id}/content} les rendait a quiconque peut
 * lire le media.</p>
 *
 * <p><strong>Pourquoi ce test regarde le STOCKAGE, et pas la fonction.</strong>
 * Le nettoyage lui-meme est eprouve format par format dans le test du meme nom de
 * {@code security-hardening-starter}. Celui-ci prouve autre chose, et c'est le
 * point qui compte : que le chemin d'envoi l'appelle VRAIMENT, sur ses trois
 * branches -- l'envoi ordinaire, l'envoi de culture, et la reparation d'un media
 * dont le fichier a disparu.</p>
 */
class ServedImagesCarryNoGpsMetadataTest {

    private final MemoryRepository repository = new MemoryRepository();
    private final MemoryStorage storage = new MemoryStorage();
    private final List<String> events = new ArrayList<>();
    private final MediaQuotaService quota = new MediaQuotaService(new InMemoryMediaQuotaRepository(),
            52428800L, 524288000L, 26214400L, 26214400L, 104857600L, 52428800L, 262144000L, 1073741824L);
    private final MediaApplicationService service = new MediaApplicationService(
            repository, storage, (event, media, correlation, owner) -> events.add(event),
            new MediaContentPolicy(100000, 100000), List.of(new ImageThumbnailStrategy(100, 100)),
            quota, new AudioTranscodingService(false, "ffmpeg", 60L));

    // ---- Chemin 1 : POST /api/v1/media ---------------------------------------

    @Test
    @DisplayName("l'envoi ordinaire stocke une image sans EXIF ni GPS")
    void theordinaryUploadStoresAnImageWithoutExifOrGps() throws Exception {
        byte[] withGps = jpegWithGps();
        assertTrue(carriesExif(withGps), "le scenario doit vraiment porter de l'EXIF");
        assertTrue(carriesGps(withGps), "et une IFD GPS");

        UploadOutcome outcome = service.uploadWithOutcome("auth-4", "terrasse.jpg", "image/jpeg", withGps,
                null, null, null, "corr", null, false, null, null, null, null, null, null);

        byte[] stored = original(outcome);
        assertFalse(carriesExif(stored), "les octets stockes ne doivent plus porter de segment EXIF");
        assertFalse(carriesGps(stored), "ni la moindre coordonnee");
        assertNotNull(ImageIO.read(new ByteArrayInputStream(stored)), "l'image doit rester lisible");
    }

    /** La taille et l'empreinte enregistrees sont celles des octets REELLEMENT stockes. */
    @Test
    @DisplayName("la ligne decrit les octets stockes, pas ceux envoyes")
    void therowDescribesTheStoredBytesNotTheUploadedOnes() throws Exception {
        byte[] withGps = jpegWithGps();

        UploadOutcome outcome = service.uploadWithOutcome("auth-4", "terrasse.jpg", "image/jpeg", withGps,
                null, null, null, "corr", null, false, null, null, null, null, null, null);

        byte[] stored = original(outcome);
        assertEquals(stored.length, outcome.media().getSizeBytes(),
                "une taille qui decrit l'envoi mentirait sur ce que le stockage contient");
        assertTrue(stored.length < withGps.length, "le nettoyage doit avoir retire quelque chose");
    }

    // ---- Chemin 2 : POST /api/v1/media/culture --------------------------------

    @Test
    @DisplayName("l'envoi de culture stocke lui aussi une image nettoyee")
    void thecultureUploadAlsoStoresAScrubbedImage() throws Exception {
        byte[] withGps = jpegWithGps();

        UploadOutcome outcome = service.uploadWithOutcome("auth-5", "oeuvre.jpg", "image/jpeg", withGps,
                null, null, null, "corr", MediaUsageType.ARTWORK_PRIMARY_IMAGE, true,
                "Daryl", "CC-BY", "EDITORIAL", Boolean.TRUE, null, null);

        byte[] stored = original(outcome);
        assertFalse(carriesExif(stored));
        assertFalse(carriesGps(stored));
    }

    // ---- Chemin 3 : la reparation d'un media dont le fichier a disparu ---------

    /**
     * La branche {@code reuseOrRepair}, qui REECRIT le fichier.
     *
     * <p>C'est le second point d'ecriture du service
     * ({@code MediaApplicationService:325}) : un media dont le fichier a disparu du
     * stockage est repose a partir des octets renvoyes. Oublier le nettoyage ici
     * aurait suffi a remettre le GPS en ligne.</p>
     */
    @Test
    @DisplayName("la reparation d'un fichier disparu repose des octets nettoyes")
    void therepairOfAMissingFileStoresScrubbedBytes() throws Exception {
        byte[] withGps = jpegWithGps();
        UploadOutcome first = service.uploadWithOutcome("auth-4", "terrasse.jpg", "image/jpeg", withGps,
                null, null, null, "corr", null, false, null, null, null, null, null, null);
        String key = first.media().getStorageKey();
        storage.data.remove(key);
        storage.writes = 0;

        UploadOutcome repaired = service.uploadWithOutcome("auth-4", "terrasse.jpg", "image/jpeg", withGps,
                null, null, null, "corr", null, false, null, null, null, null, null, null);

        assertFalse(repaired.created(), "le media existe deja : il est repare, pas recree");
        assertTrue(storage.writes > 0, "le fichier doit bien avoir ete repose");
        byte[] stored = storage.data.get(repaired.media().getStorageKey());
        assertNotNull(stored, "le fichier doit etre revenu");
        assertFalse(carriesExif(stored), "la reparation ne doit pas remettre l'EXIF en ligne");
        assertFalse(carriesGps(stored));
    }

    // ---- La vignette, deja propre par construction -----------------------------

    /**
     * La vignette n'a jamais porte de metadonnee, et ce test le fige.
     *
     * <p>Elle est reencodee par {@code ImageIO}, qui n'ecrit ni EXIF ni XMP. Rien a
     * corriger donc -- mais si quelqu'un remplacait un jour la fabrique par une
     * copie du fichier d'origine, le defaut reviendrait en silence.</p>
     */
    @Test
    @DisplayName("la vignette ne porte aucune metadonnee non plus")
    void thethumbnailCarriesNoMetadataEither() throws Exception {
        UploadOutcome outcome = service.uploadWithOutcome("auth-4", "terrasse.jpg", "image/jpeg", jpegWithGps(),
                null, null, null, "corr", null, false, null, null, null, null, null, null);

        String thumbnailKey = outcome.media().getThumbnailKey();
        assertNotNull(thumbnailKey, "le scenario doit avoir produit une vignette");
        byte[] thumbnail = storage.data.get(thumbnailKey);
        assertNotNull(thumbnail);
        assertFalse(carriesExif(thumbnail));
        assertFalse(carriesGps(thumbnail));
    }

    // ---- Outillage --------------------------------------------------------------

    private byte[] original(UploadOutcome outcome) {
        byte[] stored = storage.data.get(outcome.media().getStorageKey());
        assertNotNull(stored, "le fichier doit avoir ete stocke");
        return stored;
    }

    /**
     * Un JPEG reel, avec un segment APP1 porteur d'une IFD GPS.
     *
     * <p>Volontairement construit ici, et non partage avec le test du starter : les
     * deux modules ne partagent pas de source de test, et une fausse image ne
     * prouverait rien. Le format est celui que produisent les appareils photo --
     * en-tete TIFF gros-boutiste, IFD0 pointant vers l'IFD GPS.</p>
     */
    private static byte[] jpegWithGps() throws IOException {
        BufferedImage image = new BufferedImage(8, 4, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(0x1F, 0x2A, 0x44));
        graphics.fillRect(0, 0, 8, 4);
        graphics.dispose();
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "jpeg", jpeg));
        byte[] bytes = jpeg.toByteArray();

        byte[] exif = exifWithGps();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(bytes[0]);
        out.write(bytes[1]);
        int length = exif.length + 2;
        out.write(0xFF);
        out.write(0xE1);
        out.write((length >>> 8) & 0xFF);
        out.write(length & 0xFF);
        out.write(exif, 0, exif.length);
        out.write(bytes, 2, bytes.length - 2);
        return out.toByteArray();
    }

    private static byte[] exifWithGps() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write('E');
        out.write('x');
        out.write('i');
        out.write('f');
        out.write(0);
        out.write(0);
        out.write('M');
        out.write('M');
        writeShort(out, 42);
        writeInt(out, 8);
        // IFD0 : l'orientation, puis le pointeur vers l'IFD GPS
        writeShort(out, 2);
        writeShort(out, 0x0112);
        writeShort(out, 3);
        writeInt(out, 1);
        writeShort(out, 1);
        writeShort(out, 0);
        writeShort(out, 0x8825);
        writeShort(out, 4);
        writeInt(out, 1);
        writeInt(out, 38);
        writeInt(out, 0);
        // IFD GPS : reference et valeur de latitude
        writeShort(out, 2);
        writeShort(out, 0x0001);
        writeShort(out, 2);
        writeInt(out, 2);
        out.write('N');
        out.write(0);
        writeShort(out, 0);
        writeShort(out, 0x0002);
        writeShort(out, 5);
        writeInt(out, 3);
        writeInt(out, 74);
        writeInt(out, 0);
        // Les trois RATIONAL de la latitude : 3 degres, 52 minutes, 0 seconde
        writeInt(out, 3);
        writeInt(out, 1);
        writeInt(out, 52);
        writeInt(out, 1);
        writeInt(out, 0);
        writeInt(out, 1);
        return out.toByteArray();
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write((value >>> 24) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    private static boolean carriesExif(byte[] bytes) {
        return indexOf(bytes, new byte[] { 'E', 'x', 'i', 'f', 0, 0 }) >= 0;
    }

    /** La balise {@code GPSLatitude}, son type RATIONAL et son compte de trois. */
    private static boolean carriesGps(byte[] bytes) {
        return indexOf(bytes, new byte[] { 0x00, 0x02, 0x00, 0x05, 0x00, 0x00, 0x00, 0x03 }) >= 0;
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int index = 0; index + needle.length <= haystack.length; index++) {
            for (int offset = 0; offset < needle.length; offset++) {
                if (haystack[index + offset] != needle[offset]) {
                    continue outer;
                }
            }
            return index;
        }
        return -1;
    }

    // ---- Doublures ----------------------------------------------------------------

    static class MemoryRepository implements MediaRepository {
        final Map<UUID, MediaAsset> data = new HashMap<>();

        public MediaAsset save(MediaAsset media) {
            data.put(media.getId(), media);
            return media;
        }

        public Optional<MediaAsset> findById(UUID id) {
            return Optional.ofNullable(data.get(id));
        }

        public boolean existsByChecksumAndOwnerId(String checksum, String ownerId) {
            return findActiveByChecksumAndOwnerId(checksum, ownerId).isPresent();
        }

        /** Les medias supprimes sont exclus, comme l'index unique partiel le fait. */
        public Optional<MediaAsset> findActiveByChecksumAndOwnerId(String checksum, String ownerId) {
            return data.values().stream()
                    .filter(media -> checksum.equals(media.getChecksum())
                            && ownerId.equals(media.getOwnerId())
                            && media.getStatus() != com.yeyamo_mobile.api.media_service.domain.model.MediaStatus.DELETED)
                    .findFirst();
        }

        public List<MediaAsset> findWithFailedThumbnail(MediaType type, int limit) {
            return List.of();
        }

        public List<MediaAsset> findWithPendingThumbnail(MediaType type, int limit) {
            return List.of();
        }

        public List<MediaAsset> findWithUnservableThumbnail(MediaType type, String servablePrefix, int limit) {
            return List.of();
        }
    }

    static class MemoryStorage implements ObjectStoragePort {
        final Map<String, byte[]> data = new HashMap<>();
        int writes;

        public String store(String key, InputStream content, long length, String contentType) {
            try {
                data.put(key, content.readAllBytes());
                writes++;
                return key;
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        }

        public StoredObject open(String key) {
            byte[] bytes = data.get(key);
            if (bytes == null) {
                throw new MediaException("MEDIA_NOT_FOUND", "Media not found");
            }
            return new StoredObject(new ByteArrayInputStream(bytes), bytes.length, "application/octet-stream");
        }

        public void delete(String key) {
            data.remove(key);
        }

        public boolean exists(String key) {
            return key != null && data.containsKey(key);
        }

        public void overwrite(String key, InputStream content, long length, String contentType) {
            store(key, content, length, contentType);
        }
    }
}
