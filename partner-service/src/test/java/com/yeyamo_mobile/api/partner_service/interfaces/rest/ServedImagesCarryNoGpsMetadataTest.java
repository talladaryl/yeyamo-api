package com.yeyamo_mobile.api.partner_service.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import com.yeyamo_mobile.api.partner_service.application.PartnerService;
import com.yeyamo_mobile.api.partner_service.domain.model.DocumentSide;
import com.yeyamo_mobile.api.partner_service.domain.model.DocumentType;
import com.yeyamo_mobile.api.partner_service.domain.model.IdentityDocumentKind;
import com.yeyamo_mobile.api.partner_service.domain.model.PartnerDocument;

/**
 * AP 1.1 - Une piece justificative est stockee sans metadonnee.
 *
 * <p><strong>Pourquoi ce chemin est le plus sensible des trois.</strong>
 * {@code POST /api/v1/partners/me/documents} recoit des pieces d'identite et des
 * justificatifs de domicile, photographies au telephone.
 * {@code PartnerController:81} passait {@code file.getBytes()} directement au
 * stockage : l'EXIF de ces photos porte la position GPS du lieu de la prise de
 * vue -- c'est-a-dire, le plus souvent, le domicile de la personne --, le modele
 * de l'appareil et l'heure. Rien de tout cela n'est utile a la verification d'un
 * dossier.</p>
 *
 * <p>Ce test capture les octets REELLEMENT remis au service de stockage : c'est la
 * seule facon de prouver que le nettoyage est sur le chemin, et pas seulement
 * disponible.</p>
 */
class ServedImagesCarryNoGpsMetadataTest {

    private final PartnerService service = mock(PartnerService.class);
    private final DocumentUploadPolicy uploadPolicy = mock(DocumentUploadPolicy.class);
    private final PartnerController controller = new PartnerController(service, uploadPolicy);

    @Test
    @DisplayName("la piece televersee est stockee sans EXIF ni GPS")
    void theuploadedDocumentIsStoredWithoutExifOrGps() throws Exception {
        byte[] withGps = jpegWithGps();
        assertTrue(carriesExif(withGps), "le scenario doit vraiment porter de l'EXIF");
        assertTrue(carriesGps(withGps), "et une IFD GPS");

        when(uploadPolicy.validate(anyString(), any())).thenReturn("image/jpeg");
        when(uploadPolicy.generatedFilename(anyString())).thenReturn("document.jpg");
        when(service.addDocument(anyString(), any(), any(), any(), anyString(), anyString(), anyLong(), any(),
                any())).thenReturn(mock(PartnerDocument.class));

        controller.upload(DocumentType.OWNER_IDENTITY, IdentityDocumentKind.NATIONAL_ID_CARD, DocumentSide.FRONT,
                new MockMultipartFile("file", "piece.jpg", "image/jpeg", withGps),
                new UsernamePasswordAuthenticationToken("5", "n/a"), "corr");

        ArgumentCaptor<InputStream> stored = ArgumentCaptor.forClass(InputStream.class);
        ArgumentCaptor<Long> size = ArgumentCaptor.forClass(Long.class);
        verify(service).addDocument(eq("5"), eq(DocumentType.OWNER_IDENTITY), eq(IdentityDocumentKind.NATIONAL_ID_CARD),
                eq(DocumentSide.FRONT), anyString(), eq("image/jpeg"), size.capture(), stored.capture(),
                anyString());

        byte[] bytes = stored.getValue().readAllBytes();
        assertFalse(carriesExif(bytes), "aucun segment EXIF ne doit atteindre le stockage");
        assertFalse(carriesGps(bytes), "aucune coordonnee non plus");
        assertNotNull(ImageIO.read(new ByteArrayInputStream(bytes)), "la piece doit rester lisible");
        assertTrue(size.getValue() == bytes.length,
                "la taille enregistree doit decrire les octets stockes, pas ceux envoyes");
        assertTrue(bytes.length < withGps.length, "le nettoyage doit avoir retire quelque chose");
    }

    /** Le nettoyage vient APRES la validation du type reel : on ne decoupe que ce qu'on a verifie. */
    @Test
    @DisplayName("le type reel est valide avant tout decoupage")
    void therealTypeIsValidatedBeforeAnyCutting() throws Exception {
        byte[] withGps = jpegWithGps();
        when(uploadPolicy.validate(anyString(), any())).thenReturn("image/jpeg");
        when(uploadPolicy.generatedFilename(anyString())).thenReturn("document.jpg");
        when(service.addDocument(anyString(), any(), any(), any(), anyString(), anyString(), anyLong(), any(),
                any())).thenReturn(mock(PartnerDocument.class));

        controller.upload(DocumentType.ADDRESS_PROOF, null, null,
                new MockMultipartFile("file", "facture.jpg", "image/jpeg", withGps),
                new UsernamePasswordAuthenticationToken("5", "n/a"), "corr");

        // La validation recoit les octets D'ORIGINE : c'est elle qui decide du type.
        ArgumentCaptor<byte[]> validated = ArgumentCaptor.forClass(byte[].class);
        verify(uploadPolicy).validate(eq("image/jpeg"), validated.capture());
        assertTrue(carriesExif(validated.getValue()),
                "la validation lit l'envoi tel quel ; le nettoyage vient apres elle");
    }

    // ---- Outillage ------------------------------------------------------------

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
}
