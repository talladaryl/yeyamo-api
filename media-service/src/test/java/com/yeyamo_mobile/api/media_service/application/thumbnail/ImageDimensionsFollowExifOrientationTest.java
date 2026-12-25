package com.yeyamo_mobile.api.media_service.application.thumbnail;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * T2-D 3.1 - Les dimensions enregistrees sont celles d'APRES rotation EXIF.
 *
 * <p><strong>Le defaut.</strong> {@code ImageIO.read} ignore la balise
 * {@code Orientation}. {@code ImageThumbnailStrategy} rendait donc les
 * dimensions du capteur : une photo prise en portrait, stockee par l'appareil en
 * 4000x3000 avec {@code Orientation=6}, etait enregistree en 4000x3000. Le fil,
 * qui calcule son cadre sur ces nombres, posait un cadre PAYSAGE autour d'une
 * photo PORTRAIT -- et la vignette elle-meme sortait couchee.</p>
 *
 * <p><strong>Les images de ce test sont de vraies images.</strong> Elles sont
 * assemblees ici plutot que deposees en binaire dans le depot : un JPEG valide
 * encode par {@code ImageIO}, auquel est insere un segment APP1 « Exif\0\0 »
 * portant la balise 0x0112. Un fichier binaire committe serait opaque -- on ne
 * pourrait ni lire ce qu'il contient ni le modifier -- alors qu'ici chaque octet
 * de l'en-tete est ecrit noir sur blanc.</p>
 */
class ImageDimensionsFollowExifOrientationTest {

    private final ImageThumbnailStrategy strategy = new ImageThumbnailStrategy(480, 480);

    /**
     * Orientation=6 : un quart de tour horaire, dimensions inversees.
     *
     * <p>C'est le cas le plus courant : un telephone tenu verticalement.</p>
     */
    @Test
    @DisplayName("Orientation=6 : 40x20 au capteur devient 20x40 a l'affichage")
    void aQuarterTurnClockwiseSwapsTheDimensions() throws IOException {
        byte[] photo = jpegWithOrientation(40, 20, ExifOrientation.ROTATE_90_CW, false);

        ThumbnailStrategy.Thumbnail thumbnail = strategy.generate(photo, "image/jpeg");

        assertEquals(20, thumbnail.width(), "la largeur enregistree doit etre celle d'apres rotation");
        assertEquals(40, thumbnail.height(), "la hauteur enregistree doit etre celle d'apres rotation");
        assertDecodedSize(thumbnail, 20, 40);
    }

    /** Orientation=8 : un quart de tour antihoraire, meme inversion. */
    @Test
    @DisplayName("Orientation=8 : les dimensions s'inversent aussi")
    void aQuarterTurnCounterClockwiseSwapsTheDimensions() throws IOException {
        byte[] photo = jpegWithOrientation(40, 20, ExifOrientation.ROTATE_90_CCW, false);

        ThumbnailStrategy.Thumbnail thumbnail = strategy.generate(photo, "image/jpeg");

        assertEquals(20, thumbnail.width());
        assertEquals(40, thumbnail.height());
        assertDecodedSize(thumbnail, 20, 40);
    }

    /**
     * Orientation=3 : un demi-tour, et les dimensions NE changent PAS.
     *
     * <p>C'est la verification qui distingue « on a lu la balise » de « on
     * inverse des que la balise existe ».</p>
     */
    @Test
    @DisplayName("Orientation=3 : demi-tour, dimensions inchangees")
    void aHalfTurnKeepsTheDimensions() throws IOException {
        byte[] photo = jpegWithOrientation(40, 20, ExifOrientation.ROTATE_180, false);

        ThumbnailStrategy.Thumbnail thumbnail = strategy.generate(photo, "image/jpeg");

        assertEquals(40, thumbnail.width(), "un demi-tour n'inverse rien");
        assertEquals(20, thumbnail.height());
        assertDecodedSize(thumbnail, 40, 20);
    }

    /** L'ordre des octets gros-boutiste est lu lui aussi. */
    @Test
    @DisplayName("Orientation=6 en gros-boutiste : meme resultat")
    void theBigEndianByteOrderIsReadToo() throws IOException {
        byte[] photo = jpegWithOrientation(40, 20, ExifOrientation.ROTATE_90_CW, true);

        ThumbnailStrategy.Thumbnail thumbnail = strategy.generate(photo, "image/jpeg");

        assertEquals(20, thumbnail.width());
        assertEquals(40, thumbnail.height());
    }

    /** Sans balise, rien ne change : le comportement d'avant, intact. */
    @Test
    @DisplayName("Sans EXIF, les dimensions sont celles du fichier")
    void withoutAnyExifNothingChanges() throws IOException {
        byte[] photo = jpeg(40, 20);

        ThumbnailStrategy.Thumbnail thumbnail = strategy.generate(photo, "image/jpeg");

        assertEquals(40, thumbnail.width());
        assertEquals(20, thumbnail.height());
    }

    /**
     * Un EXIF illisible ne fait pas echouer l'envoi.
     *
     * <p>Une orientation qu'on ne sait pas lire doit rendre la photo comme avant,
     * jamais empecher de la publier.</p>
     */
    @Test
    @DisplayName("Un en-tete EXIF illisible est ignore, pas fatal")
    void anUnreadableExifHeaderIsIgnored() throws IOException {
        byte[] valid = jpegWithOrientation(40, 20, ExifOrientation.ROTATE_90_CW, false);
        /*
         * L'ordre des octets de l'en-tete TIFF est abime, et lui seul : le JPEG
         * reste parfaitement valide pour le decodeur -- la longueur du segment
         * n'est pas touchee --, mais l'EXIF ne veut plus rien dire. C'est la
         * forme de corruption qu'il faut eprouver : abimer la longueur du
         * segment casserait l'image entiere, ce qui ne dit rien du lecteur
         * d'orientation.
         *
         * Position 12 : 2 (SOI) + 2 (marqueur APP1) + 2 (longueur) + 6 (Exif\0\0).
         */
        byte[] broken = valid.clone();
        broken[12] = 0;

        ThumbnailStrategy.Thumbnail thumbnail = strategy.generate(broken, "image/jpeg");

        assertEquals(40, thumbnail.width(), "le repli est l'orientation normale");
        assertEquals(20, thumbnail.height());
    }

    /** Une valeur hors des huit orientations connues est ignoree. */
    @Test
    @DisplayName("Une orientation hors bornes vaut 1")
    void anOutOfRangeOrientationIsNormal() throws IOException {
        byte[] photo = jpegWithOrientation(40, 20, 42, false);

        assertEquals(ExifOrientation.NORMAL, ExifOrientation.read(photo));
        assertEquals(40, strategy.generate(photo, "image/jpeg").width());
    }

    /** La vignette elle-meme est tournee, pas seulement les nombres. */
    private void assertDecodedSize(ThumbnailStrategy.Thumbnail thumbnail, int width, int height)
            throws IOException {
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(thumbnail.bytes()));
        assertEquals(width, decoded.getWidth(), "les pixels de la vignette doivent etre tournes aussi");
        assertEquals(height, decoded.getHeight(), "les pixels de la vignette doivent etre tournes aussi");
    }

    /** Un JPEG valide, sans metadonnee. */
    private static byte[] jpeg(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", out);
        return out.toByteArray();
    }

    /**
     * Le meme JPEG, avec un segment APP1 « Exif\0\0 » insere apres le SOI.
     *
     * <p>Le segment contient un en-tete TIFF minimal et une seule entree : la
     * balise 0x0112 ({@code Orientation}), de type SHORT, dont la valeur tient
     * dans les quatre octets de l'entree.</p>
     */
    private static byte[] jpegWithOrientation(int width, int height, int orientation, boolean bigEndian)
            throws IOException {
        byte[] base = jpeg(width, height);
        byte[] tiff = tiffHeaderWithOrientation(orientation, bigEndian);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(base, 0, 2); // SOI
        int segmentLength = 2 + 6 + tiff.length;
        out.write(0xFF);
        out.write(0xE1);
        out.write((segmentLength >> 8) & 0xFF);
        out.write(segmentLength & 0xFF);
        out.write(new byte[] {'E', 'x', 'i', 'f', 0, 0});
        out.write(tiff);
        out.write(base, 2, base.length - 2);
        return out.toByteArray();
    }

    private static byte[] tiffHeaderWithOrientation(int orientation, boolean bigEndian) {
        ByteArrayOutputStream tiff = new ByteArrayOutputStream();
        if (bigEndian) {
            tiff.write('M');
            tiff.write('M');
        } else {
            tiff.write('I');
            tiff.write('I');
        }
        write16(tiff, 42, bigEndian);
        write32(tiff, 8, bigEndian);   // la premiere IFD commence juste apres
        write16(tiff, 1, bigEndian);   // une seule entree
        write16(tiff, 0x0112, bigEndian); // Orientation
        write16(tiff, 3, bigEndian);   // type SHORT
        write32(tiff, 1, bigEndian);   // un seul element
        write16(tiff, orientation, bigEndian);
        write16(tiff, 0, bigEndian);   // bourrage des quatre octets de valeur
        write32(tiff, 0, bigEndian);   // pas d'IFD suivante
        return tiff.toByteArray();
    }

    private static void write16(ByteArrayOutputStream out, int value, boolean bigEndian) {
        if (bigEndian) {
            out.write((value >> 8) & 0xFF);
            out.write(value & 0xFF);
        } else {
            out.write(value & 0xFF);
            out.write((value >> 8) & 0xFF);
        }
    }

    private static void write32(ByteArrayOutputStream out, int value, boolean bigEndian) {
        if (bigEndian) {
            out.write((value >> 24) & 0xFF);
            out.write((value >> 16) & 0xFF);
            out.write((value >> 8) & 0xFF);
            out.write(value & 0xFF);
        } else {
            out.write(value & 0xFF);
            out.write((value >> 8) & 0xFF);
            out.write((value >> 16) & 0xFF);
            out.write((value >> 24) & 0xFF);
        }
    }
}
