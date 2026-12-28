package com.yeyamo_mobile.api.media_service.application.video;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.application.MediaContentPolicy;
import com.yeyamo_mobile.api.media_service.application.MediaException;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;

/**
 * Partie 5 - le type d'une video est juge sur son CONTENU, jamais sur ce qu'on
 * en dit.
 *
 * <p><strong>Pourquoi cela compte ici en particulier.</strong> Le
 * {@code Content-Type} d'un envoi multipart est choisi par le client : n'importe
 * qui peut annoncer {@code video/mp4} en envoyant autre chose. Et la video a la
 * limite de taille la plus GENEREUSE du service -- 100 Mo, contre 10 pour une
 * image. Sans controle du contenu reel, annoncer {@code video/mp4} serait le moyen
 * le plus simple de deposer 100 Mo de n'importe quoi dans R2.</p>
 *
 * <p>Le controle existait deja ({@code MediaContentPolicy.videoMagic}) ; ce test
 * le cloue, parce que la partie 5 repose dessus : la sonde ffprobe ne tourne
 * qu'apres, et ffprobe sur un fichier arbitraire est un risque qu'on ne prend
 * pas.</p>
 */
class EventVideoRejectedByRealTypeTest {

    private final MediaContentPolicy policy = new MediaContentPolicy(10_485_760L, 104_857_600L);

    private static byte[] withPrefix(byte[] prefix) {
        byte[] bytes = new byte[64];
        System.arraycopy(prefix, 0, bytes, 0, prefix.length);
        return bytes;
    }

    /** Un vrai MP4 : la boite {@code ftyp} aux octets 4 a 7. */
    private static byte[] realMp4() {
        byte[] bytes = new byte[64];
        bytes[4] = 'f'; bytes[5] = 't'; bytes[6] = 'y'; bytes[7] = 'p';
        bytes[8] = 'i'; bytes[9] = 's'; bytes[10] = 'o'; bytes[11] = 'm';
        return bytes;
    }

    @Test
    @DisplayName("un vrai MP4 annonce comme tel est accepte")
    void arealMp4IsAccepted() {
        assertEquals(MediaType.VIDEO, policy.validate("video/mp4", realMp4()));
    }

    /**
     * Le cas qui compte : un exécutable deguise en video.
     *
     * <p>{@code MZ} est l'en-tete d'un exécutable Windows, {@code \u007fELF} celui
     * d'un binaire Linux. Ni l'un ni l'autre ne doit entrer dans R2 sous un nom de
     * video -- et surtout pas etre confie ensuite a ffprobe.</p>
     */
    @Test
    @DisplayName("un executable annonce comme une video est refuse")
    void anExecutableAnnouncedAsAVideoIsRefused() {
        byte[][] hostile = {
                { 'M', 'Z' },                                  // exécutable Windows
                { 0x7f, 'E', 'L', 'F' },                       // binaire Linux
                { '#', '!', '/', 'b', 'i', 'n', '/', 's', 'h' }, // script shell
                { 'P', 'K', 0x03, 0x04 },                      // archive ZIP
                { '%', 'P', 'D', 'F' },                        // document PDF
        };
        for (byte[] prefix : hostile) {
            MediaException refused = assertThrows(MediaException.class,
                    () -> policy.validate("video/mp4", withPrefix(prefix)),
                    "un fichier commencant par " + new String(prefix,
                            java.nio.charset.StandardCharsets.ISO_8859_1) + " devrait etre refuse");
            assertEquals("INVALID_MEDIA_CONTENT", refused.getCode());
            assertTrue(refused.getMessage().contains("signature"), refused.getMessage());
        }
    }

    @Test
    @DisplayName("une image annoncee comme une video est refusee")
    void animageAnnouncedAsAVideoIsRefused() {
        byte[] jpeg = withPrefix(new byte[] { (byte) 0xff, (byte) 0xd8, (byte) 0xff });

        MediaException refused = assertThrows(MediaException.class,
                () -> policy.validate("video/mp4", jpeg));
        assertEquals("INVALID_MEDIA_CONTENT", refused.getCode());
    }

    /**
     * Et l'inverse : une video annoncee comme une image.
     *
     * <p>Le sens compte, parce que la limite de taille est appliquee d'apres le
     * type DECLARE. Une video de 80 Mo annoncee {@code image/jpeg} est refusee pour
     * sa taille avant meme d'arriver aux octets magiques -- mais si elle tenait
     * dans 10 Mo, c'est la signature qui la refuserait.</p>
     */
    @Test
    @DisplayName("une video annoncee comme une image est refusee aussi")
    void avideoAnnouncedAsAnImageIsRefusedToo() {
        MediaException refused = assertThrows(MediaException.class,
                () -> policy.validate("image/jpeg", realMp4()));
        assertEquals("INVALID_MEDIA_CONTENT", refused.getCode());
    }

    @Test
    @DisplayName("un fichier vide ou trop court est refuse")
    void anEmptyOrTruncatedFileIsRefused() {
        assertThrows(MediaException.class, () -> policy.validate("video/mp4", new byte[0]));
        // Douze octets au plus : les signatures en demandent treize.
        assertThrows(MediaException.class, () -> policy.validate("video/mp4", new byte[12]));
    }

    @Test
    @DisplayName("un type declare inconnu est refuse avant tout le reste")
    void anUnknownDeclaredTypeIsRefusedFirst() {
        assertThrows(MediaException.class, () -> policy.validate("video/x-msvideo", realMp4()));
        assertThrows(MediaException.class, () -> policy.validate("application/octet-stream", realMp4()));
    }
}
