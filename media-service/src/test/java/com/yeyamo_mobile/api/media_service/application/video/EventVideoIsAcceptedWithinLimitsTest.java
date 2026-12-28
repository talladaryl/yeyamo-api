package com.yeyamo_mobile.api.media_service.application.video;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.application.MediaContentPolicy;
import com.yeyamo_mobile.api.media_service.application.MediaException;
import com.yeyamo_mobile.api.media_service.application.VideoProbe;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;

/**
 * Partie 5 - une video dans les limites passe, hors des limites non.
 *
 * <p>Les trois limites : 60 secondes, 100 Mo, et un conteneur mp4 ou mov.</p>
 *
 * <p><strong>Le vrai plafond est celui de Tomcat.</strong>
 * {@code spring.servlet.multipart.max-file-size} refuse AVANT que la politique ne
 * soit consultee : la laisser a 50 Mo en face d'une regle a 100 Mo rendait la
 * regle inatteignable, et le refus arrivait en 413 sans explication. Les deux
 * valeurs ont ete montees ensemble, avec celle du mobile.</p>
 */
class EventVideoIsAcceptedWithinLimitsTest {

    /** La politique telle que la configuration de production la construit. */
    private final MediaContentPolicy content =
            new MediaContentPolicy(10_485_760L, 104_857_600L);
    private final EventVideoPolicy duration = new EventVideoPolicy(60);

    /** Les douze premiers octets d'un MP4 : la boite {@code ftyp}. */
    private static byte[] mp4(int totalBytes) {
        byte[] bytes = new byte[Math.max(16, totalBytes)];
        bytes[4] = 'f'; bytes[5] = 't'; bytes[6] = 'y'; bytes[7] = 'p';
        bytes[8] = 'i'; bytes[9] = 's'; bytes[10] = 'o'; bytes[11] = 'm';
        return bytes;
    }

    @Test
    @DisplayName("une video de 45 secondes et 80 Mo est acceptee")
    void aVideoWithinEveryLimitIsAccepted() {
        assertDoesNotThrow(() ->
                content.validateDeclaredSize("video/mp4", 80L * 1024 * 1024));
        assertDoesNotThrow(() -> duration.validate(
                new VideoProbe.Probe(1080, 1920, 45_000L, "h264", "aac")));
    }

    @Test
    @DisplayName("la limite de poids est bien de 100 Mo, pas de 50")
    void theSizeLimitIsAHundredMegabytes() {
        assertDoesNotThrow(() -> content.validateDeclaredSize("video/mp4", 100L * 1024 * 1024));

        MediaException tooBig = assertThrows(MediaException.class,
                () -> content.validateDeclaredSize("video/mp4", 100L * 1024 * 1024 + 1));
        assertEquals("INVALID_MEDIA_SIZE", tooBig.getCode());
    }

    @Test
    @DisplayName("exactement 60 secondes passe, 61 non")
    void sixtySecondsIsTheBoundary() {
        assertDoesNotThrow(() -> duration.validate(
                new VideoProbe.Probe(1080, 1920, 60_000L, "h264", "aac")));

        MediaException tooLong = assertThrows(MediaException.class, () -> duration.validate(
                new VideoProbe.Probe(1080, 1920, 61_000L, "h264", "aac")));
        assertEquals("EVENT_VIDEO_TOO_LONG", tooLong.getCode());
        // Le message donne la duree MESUREE : la regle d'abord, la raison ensuite.
        assertTrue(tooLong.getMessage().contains("61"), tooLong.getMessage());
        assertTrue(tooLong.getMessage().contains("60"), tooLong.getMessage());
    }

    @Test
    @DisplayName("une duree inconnue n'est pas un refus")
    void anUnknownDurationIsNotARefusal() {
        assertDoesNotThrow(() -> duration.validate(
                new VideoProbe.Probe(1080, 1920, null, "h264", "aac")));
    }

    @Test
    @DisplayName("mp4 et mov sont reconnus comme des videos")
    void mp4AndMovAreVideos() {
        for (String mime : new String[] { "video/mp4", "video/quicktime" }) {
            assertEquals(MediaType.VIDEO, content.validate(mime, mp4(32)),
                    mime + " devrait etre reconnu comme une video");
        }
    }

    /**
     * Le type REEL est verifie par le contenu, pas par ce que l'appelant declare.
     *
     * <p>Detaille par {@code EventVideoRejectedByRealTypeTest} ; verifie ici aussi,
     * parce qu'une limite de taille sur un fichier qui n'est pas une video ne
     * protege de rien.</p>
     */
    @Test
    @DisplayName("un fichier qui n'est pas une video est refuse malgre son type declare")
    void aFileThatIsNotAVideoIsRefused() {
        byte[] notAVideo = new byte[32];
        notAVideo[0] = 'h'; notAVideo[1] = 'e'; notAVideo[2] = 'l'; notAVideo[3] = 'l';

        MediaException refused = assertThrows(MediaException.class,
                () -> content.validate("video/mp4", notAVideo));
        assertEquals("INVALID_MEDIA_CONTENT", refused.getCode());
    }

    /**
     * Les trois limites disent la meme chose des deux cotes.
     *
     * <p>Une limite recopiee est une limite qui diverge : si le mobile annonce
     * 100 Mo et le serveur 50, la personne televerse pendant des minutes pour
     * finir sur un 413.</p>
     */
    @Test
    @DisplayName("le mobile annonce les memes limites que le serveur")
    void theMobileAnnouncesTheSameLimits() throws java.io.IOException {
        java.nio.file.Path mobile = java.nio.file.Path.of("..", "yeyamo-mobile-expo58",
                "src", "features", "media", "media.utils.ts");
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.exists(mobile),
                "le depot mobile n'est pas a cote");

        String source = java.nio.file.Files.readString(mobile, java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(source.contains("MAX_VIDEO_UPLOAD_BYTES = 100 * 1024 * 1024"),
                "le mobile doit annoncer 100 Mo, comme le serveur");
    }
}
