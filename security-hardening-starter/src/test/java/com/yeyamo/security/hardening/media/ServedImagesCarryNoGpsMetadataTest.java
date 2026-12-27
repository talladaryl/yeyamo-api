package com.yeyamo.security.hardening.media;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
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
import java.nio.charset.StandardCharsets;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * AP 1.1 - Une image servie ne porte plus aucune metadonnee.
 *
 * <p><strong>Ce qui etait stocke, et rendu.</strong> Les octets ORIGINAUX,
 * intacts. {@code ExifOrientation} de media-service LISAIT la balise
 * d'orientation pour dimensionner la vignette, et son propre commentaire le
 * disait : « Rien d'autre n'est decode -- ni vignette EXIF, ni GPS, ni
 * fabricant. » Le fichier partait donc au stockage avec sa position GPS, son
 * modele d'appareil et sa date de prise de vue, et
 * {@code GET /api/v1/media/{id}/content} les rendait tels quels.</p>
 *
 * <p><strong>L'image de ce test est une VRAIE image.</strong> Elle est encodee
 * par {@code ImageIO}, puis on lui greffe un segment EXIF construit a la main qui
 * porte une IFD GPS complete -- latitude, longitude, references nord et est -- et
 * une balise d'orientation. C'est la seule facon de prouver le retrait : un
 * fichier fabrique sans EXIF ne prouverait rien.</p>
 *
 * <p>Les trois formats acceptes par {@code MediaContentPolicy} sont couverts :
 * JPEG (segment APP1), PNG (blocs {@code eXIf} et {@code tEXt}) et WebP (bloc
 * {@code EXIF} du conteneur RIFF).</p>
 */
class ServedImagesCarryNoGpsMetadataTest {

    /** Une latitude reconnaissable dans les octets : 3 degres, 52 minutes, 0 seconde. */
    private static final int GPS_DEGREES = 3;
    private static final int GPS_MINUTES = 52;

    // ---- JPEG ---------------------------------------------------------------

    @Test
    @DisplayName("un JPEG porteur de GPS en sort sans la moindre trace")
    void ajpegCarryingGpsComesOutWithoutATrace() throws IOException {
        byte[] withGps = jpegWithExif(1);
        assertTrue(containsExifSignature(withGps), "le scenario doit vraiment porter de l'EXIF");
        assertTrue(containsGpsSignature(withGps), "et une IFD GPS");

        byte[] scrubbed = ImageMetadataScrubber.scrub(withGps, "image/jpeg");

        assertFalse(containsExifSignature(scrubbed), "le segment APP1 doit avoir disparu");
        assertFalse(containsGpsSignature(scrubbed), "aucune coordonnee ne doit subsister");
        assertNotNull(ImageIO.read(new ByteArrayInputStream(scrubbed)), "l'image doit rester lisible");
    }

    @Test
    @DisplayName("les pixels d'un JPEG deja droit ne sont pas reencodes")
    void thepixelsOfAnUprightJpegAreNotReencoded() throws IOException {
        byte[] plain = jpeg();
        byte[] withGps = jpegWithExif(1);

        byte[] scrubbed = ImageMetadataScrubber.scrub(withGps, "image/jpeg");

        assertArrayEquals(plain, scrubbed,
                "une image droite garde ses octets d'image : seuls les segments de metadonnees partent");
    }

    /**
     * Une image TOURNEE est reencodee, et c'est inevitable.
     *
     * <p>Son orientation vit dans l'EXIF qu'on retire : la retirer sans
     * l'appliquer afficherait la photo couchee. C'est le seul cas ou les pixels
     * bougent.</p>
     */
    @Test
    @DisplayName("un JPEG tourne est redresse, et ses metadonnees partent aussi")
    void arotatedJpegIsUprightedAndAlsoLosesItsMetadata() throws IOException {
        byte[] rotated = jpegWithExif(6);
        assertEquals(6, ImageMetadataScrubber.orientationOf(rotated), "le scenario doit porter l'orientation 6");

        byte[] scrubbed = ImageMetadataScrubber.scrub(rotated, "image/jpeg");

        assertFalse(containsExifSignature(scrubbed));
        assertFalse(containsGpsSignature(scrubbed));
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(scrubbed));
        assertNotNull(image);
        // L'image source fait 8 de large sur 4 de haut ; un quart de tour l'inverse.
        assertEquals(4, image.getWidth(), "un quart de tour inverse largeur et hauteur");
        assertEquals(8, image.getHeight());
        assertEquals(ImageMetadataScrubber.ORIENTATION_NORMAL,
                ImageMetadataScrubber.orientationOf(scrubbed),
                "l'orientation est desormais dans les pixels, plus dans une balise");
    }

    @Test
    @DisplayName("un commentaire JPEG part aussi")
    void ajpegCommentAlsoGoes() throws IOException {
        byte[] withComment = withSegment(jpeg(), 0xFFFE, "Photographie prise a Yaounde".getBytes(StandardCharsets.UTF_8));
        assertTrue(contains(withComment, "Yaounde".getBytes(StandardCharsets.UTF_8)));

        byte[] scrubbed = ImageMetadataScrubber.scrub(withComment, "image/jpeg");

        assertFalse(contains(scrubbed, "Yaounde".getBytes(StandardCharsets.UTF_8)),
                "le segment COM peut porter n'importe quel texte : il part");
    }

    /** Le profil de couleur, lui, reste : il ne designe personne. */
    @Test
    @DisplayName("le profil de couleur ICC est conserve")
    void thecolourProfileIsKept() throws IOException {
        byte[] marker = "ICC_PROFILE".getBytes(StandardCharsets.US_ASCII);
        byte[] withIcc = withSegment(jpeg(), 0xFFE2, marker);

        byte[] scrubbed = ImageMetadataScrubber.scrub(withIcc, "image/jpeg");

        assertTrue(contains(scrubbed, marker),
                "jeter APP2 changerait les couleurs, et ce segment ne porte aucune donnee personnelle");
    }

    // ---- PNG ----------------------------------------------------------------

    @Test
    @DisplayName("un PNG perd ses blocs eXIf et tEXt")
    void apngLosesItsExifAndTextChunks() throws IOException {
        byte[] withChunks = pngWith("eXIf", exifPayloadWithGps(1));
        withChunks = insertPngChunk(withChunks, "tEXt",
                ("Comment\u0000Prise a Yaounde").getBytes(StandardCharsets.ISO_8859_1));
        assertTrue(containsGpsSignature(withChunks), "le scenario doit porter une IFD GPS");

        byte[] scrubbed = ImageMetadataScrubber.scrub(withChunks, "image/png");

        assertFalse(contains(scrubbed, "eXIf".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(contains(scrubbed, "tEXt".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(containsGpsSignature(scrubbed));
        assertNotNull(ImageIO.read(new ByteArrayInputStream(scrubbed)), "l'image doit rester lisible");
    }

    @Test
    @DisplayName("un PNG sans metadonnee n'est pas touche")
    void apngWithoutMetadataIsNotTouched() throws IOException {
        byte[] plain = png();

        assertArrayEquals(plain, ImageMetadataScrubber.scrub(plain, "image/png"),
                "aucun reencodage, aucune perte, quand il n'y a rien a retirer");
    }

    // ---- WebP ----------------------------------------------------------------

    @Test
    @DisplayName("un WebP perd son bloc EXIF et ne l'annonce plus")
    void awebpLosesItsExifChunkAndStopsAnnouncingIt() {
        byte[] withExif = webpWithExif();
        assertTrue(contains(withExif, "EXIF".getBytes(StandardCharsets.US_ASCII)));
        assertTrue(containsGpsSignature(withExif));

        byte[] scrubbed = ImageMetadataScrubber.scrub(withExif, "image/webp");

        assertFalse(contains(scrubbed, "EXIF".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(containsGpsSignature(scrubbed));
        // Le drapeau EXIF du bloc VP8X ne doit plus etre leve : il ferait chercher
        // un bloc qui n'existe plus.
        int vp8x = indexOf(scrubbed, "VP8X".getBytes(StandardCharsets.US_ASCII), 0);
        assertTrue(vp8x > 0, "le bloc VP8X doit rester");
        assertEquals(0, scrubbed[vp8x + 8] & 0x0C, "les bits EXIF et XMP doivent etre eteints");
        // La taille du conteneur doit suivre : elle couvre tout ce qui suit les huit
        // premiers octets.
        long declared = (scrubbed[4] & 0xFFL) | ((scrubbed[5] & 0xFFL) << 8)
                | ((scrubbed[6] & 0xFFL) << 16) | ((scrubbed[7] & 0xFFL) << 24);
        assertEquals(scrubbed.length - 8L, declared, "une taille fausse rend le fichier illisible");
    }

    // ---- Les cas qui ne doivent rien casser -----------------------------------

    @Test
    @DisplayName("un type non image n'est pas touche")
    void anonImageTypeIsNotTouched() {
        byte[] pdf = "%PDF-1.4 ...".getBytes(StandardCharsets.US_ASCII);

        assertArrayEquals(pdf, ImageMetadataScrubber.scrub(pdf, "application/pdf"));
    }

    @Test
    @DisplayName("une entree vide ou absente ne leve pas")
    void anemptyOrAbsentInputDoesNotThrow() {
        assertEquals(null, ImageMetadataScrubber.scrub(null, "image/jpeg"));
        assertArrayEquals(new byte[0], ImageMetadataScrubber.scrub(new byte[0], "image/jpeg"));
    }

    /**
     * Un fichier tronque ne rend JAMAIS l'original.
     *
     * <p>C'est la regle qui compte : plutot qu'un fichier illisible ou, pire, un
     * original porteur de GPS, le nettoyage leve. Un envoi refuse vaut mieux
     * qu'une position publiee.</p>
     */
    @Test
    @DisplayName("un JPEG illisible est refuse, jamais rendu tel quel")
    void anunreadableJpegIsRefusedNeverReturnedAsIs() {
        byte[] broken = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0x00, 0x20, 'E', 'x', 'i', 'f', 0, 0 };

        try {
            byte[] result = ImageMetadataScrubber.scrub(broken, "image/jpeg");
            assertFalse(containsExifSignature(result), "si quelque chose est rendu, il est propre");
        } catch (ImageMetadataScrubber.UnscrubbableImageException expected) {
            assertTrue(expected.getMessage() != null && !expected.getMessage().isBlank());
        }
    }

    // ---- Fabrication des images du scenario -------------------------------------

    private static byte[] jpeg() throws IOException {
        BufferedImage image = new BufferedImage(8, 4, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(0x1F, 0x2A, 0x44));
        graphics.fillRect(0, 0, 8, 4);
        graphics.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "jpeg", out));
        return out.toByteArray();
    }

    private static byte[] png() throws IOException {
        BufferedImage image = new BufferedImage(8, 4, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "png", out));
        return out.toByteArray();
    }

    /** Un JPEG reel, avec un segment APP1 porteur d'orientation ET d'une IFD GPS. */
    private static byte[] jpegWithExif(int orientation) throws IOException {
        return withSegment(jpeg(), 0xFFE1, exifPayloadWithGps(orientation));
    }

    /** Insere un segment juste apres le marqueur de debut d'image. */
    private static byte[] withSegment(byte[] jpeg, int marker, byte[] payload) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg[0]);
        out.write(jpeg[1]);
        int length = payload.length + 2;
        out.write((marker >>> 8) & 0xFF);
        out.write(marker & 0xFF);
        out.write((length >>> 8) & 0xFF);
        out.write(length & 0xFF);
        out.write(payload, 0, payload.length);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    /**
     * Une charge EXIF complete : en-tete TIFF, IFD0 avec l'orientation et le
     * pointeur vers l'IFD GPS, puis l'IFD GPS avec latitude et longitude.
     *
     * <p>Tout est en gros-boutiste (« MM »), comme le produisent la plupart des
     * appareils photo.</p>
     */
    private static byte[] exifPayloadWithGps(int orientation) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write('E');
        out.write('x');
        out.write('i');
        out.write('f');
        out.write(0);
        out.write(0);
        // --- en-tete TIFF, a partir d'ici tous les decalages sont relatifs
        ByteArrayOutputStream tiff = new ByteArrayOutputStream();
        tiff.write('M');
        tiff.write('M');
        writeShort(tiff, 42);
        writeInt(tiff, 8); // IFD0 commence juste apres l'en-tete

        // --- IFD0 : deux entrees
        writeShort(tiff, 2);
        // Orientation (0x0112), SHORT, 1 valeur
        writeShort(tiff, 0x0112);
        writeShort(tiff, 3);
        writeInt(tiff, 1);
        writeShort(tiff, orientation);
        writeShort(tiff, 0);
        // GPSInfoIFDPointer (0x8825), LONG, 1 valeur
        writeShort(tiff, 0x8825);
        writeShort(tiff, 4);
        writeInt(tiff, 1);
        // 8 (en-tete) + 2 (compte) + 24 (deux entrees) + 4 (lien IFD suivant) = 38
        writeInt(tiff, 38);
        writeInt(tiff, 0); // pas d'IFD1

        // --- IFD GPS : reference nord, latitude, reference est, longitude
        writeShort(tiff, 4);
        writeShort(tiff, 0x0001); // GPSLatitudeRef
        writeShort(tiff, 2);
        writeInt(tiff, 2);
        tiff.write('N');
        tiff.write(0);
        writeShort(tiff, 0);
        writeShort(tiff, 0x0002); // GPSLatitude, 3 RATIONAL
        writeShort(tiff, 5);
        writeInt(tiff, 3);
        writeInt(tiff, 110); // ou se trouvent les 24 octets de la valeur
        writeShort(tiff, 0x0003); // GPSLongitudeRef
        writeShort(tiff, 2);
        writeInt(tiff, 2);
        tiff.write('E');
        tiff.write(0);
        writeShort(tiff, 0);
        writeShort(tiff, 0x0004); // GPSLongitude, 3 RATIONAL
        writeShort(tiff, 5);
        writeInt(tiff, 3);
        writeInt(tiff, 134);
        writeInt(tiff, 0); // fin de l'IFD GPS

        // --- les valeurs RATIONAL, a l'adresse annoncee
        writeRational(tiff, GPS_DEGREES);
        writeRational(tiff, GPS_MINUTES);
        writeRational(tiff, 0);
        writeRational(tiff, 11);
        writeRational(tiff, 31);
        writeRational(tiff, 0);

        byte[] body = tiff.toByteArray();
        out.write(body, 0, body.length);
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

    private static void writeRational(ByteArrayOutputStream out, int numerator) {
        writeInt(out, numerator);
        writeInt(out, 1);
    }

    /** Un PNG reel, avec un bloc supplementaire insere juste apres l'en-tete IHDR. */
    private static byte[] pngWith(String chunk, byte[] payload) throws IOException {
        return insertPngChunk(png(), chunk, payload);
    }

    private static byte[] insertPngChunk(byte[] source, String chunk, byte[] payload) {
        // Le bloc est insere apres la signature et IHDR : 8 + (4 + 4 + 13 + 4) = 33.
        int at = 33;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(source, 0, at);
        writeInt(out, payload.length);
        byte[] type = chunk.getBytes(StandardCharsets.US_ASCII);
        out.write(type, 0, 4);
        out.write(payload, 0, payload.length);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(type);
        crc.update(payload);
        writeInt(out, (int) crc.getValue());
        out.write(source, at, source.length - at);
        return out.toByteArray();
    }

    /**
     * Un WebP minimal mais structurellement juste : conteneur RIFF, bloc VP8X avec
     * son drapeau EXIF leve, un bloc d'image, puis le bloc EXIF.
     *
     * <p>Il n'est pas decodable par {@code ImageIO} -- le JDK ne lit pas WebP --
     * et ce test ne le lui demande pas : il verifie le decoupage du conteneur, qui
     * est tout ce que le nettoyage touche.</p>
     */
    private static byte[] webpWithExif() {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        // VP8X : 10 octets, premier octet = drapeaux (0x08 = EXIF)
        body.write('V');
        body.write('P');
        body.write('8');
        body.write('X');
        writeIntLe(body, 10);
        body.write(0x08);
        for (int index = 0; index < 9; index++) {
            body.write(0);
        }
        // Un bloc d'image, dont le contenu importe peu ici
        body.write('V');
        body.write('P');
        body.write('8');
        body.write('L');
        writeIntLe(body, 4);
        body.write(0x2F);
        body.write(0);
        body.write(0);
        body.write(0);
        // Le bloc EXIF, avec la meme IFD GPS que le JPEG
        byte[] exif = exifPayloadWithGps(1);
        body.write('E');
        body.write('X');
        body.write('I');
        body.write('F');
        writeIntLe(body, exif.length);
        body.write(exif, 0, exif.length);
        if (exif.length % 2 == 1) {
            body.write(0);
        }

        byte[] payload = body.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write('R');
        out.write('I');
        out.write('F');
        out.write('F');
        writeIntLe(out, 4 + payload.length);
        out.write('W');
        out.write('E');
        out.write('B');
        out.write('P');
        out.write(payload, 0, payload.length);
        return out.toByteArray();
    }

    private static void writeIntLe(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 24) & 0xFF);
    }

    // ---- Recherche dans les octets ------------------------------------------

    private static boolean containsExifSignature(byte[] bytes) {
        return contains(bytes, new byte[] { 'E', 'x', 'i', 'f', 0, 0 });
    }

    /**
     * La signature d'une IFD GPS telle que ce test l'ecrit : la balise
     * {@code GPSLatitude} suivie de son type RATIONAL et de son compte.
     */
    private static boolean containsGpsSignature(byte[] bytes) {
        return contains(bytes, new byte[] { 0x00, 0x02, 0x00, 0x05, 0x00, 0x00, 0x00, 0x03 });
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        return indexOf(haystack, needle, 0) >= 0;
    }

    private static int indexOf(byte[] haystack, byte[] needle, int from) {
        outer:
        for (int index = from; index + needle.length <= haystack.length; index++) {
            for (int offset = 0; offset < needle.length; offset++) {
                if (haystack[index + offset] != needle[offset]) {
                    continue outer;
                }
            }
            return index;
        }
        return -1;
    }
}
