package com.yeyamo_mobile.api.media_service.application.video;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.application.MediaException;
import com.yeyamo_mobile.api.media_service.application.MediaPayload;

/**
 * F2.3 - Aucune video n'est stockee avec sa position, meme quand le nettoyage
 * echoue.
 *
 * <p><strong>Ce qui etait fait avant.</strong> {@code EventVideoGuard} rendait
 * l'original TEL QUEL quand {@code VideoMetadataScrubber} n'aboutissait pas, et
 * son commentaire l'assumait : « un echec garde l'original, il ne refuse pas
 * l'envoi ». Une video conservant son atome {@code ©xyz} -- la position de la
 * prise de vue, en ISO 6709 -- etait donc stockee, puis servie publiquement par
 * {@code GET /api/v1/media/&#123;id&#125;/content}.</p>
 *
 * <p><strong>Pourquoi refuser est le bon arbitrage.</strong> Un envoi refuse se
 * recommence : la personne reappuie, et le message lui dit quoi faire. Une
 * position publiee ne se reprend pas. Entre une gene et une fuite, on choisit la
 * gene.</p>
 *
 * <p><strong>Ce test n'a pas besoin de ffmpeg.</strong> Le cas eprouve est
 * precisement celui ou le nettoyage N'ABOUTIT PAS : il suffit d'un nettoyeur qui
 * rend {@code Optional.empty()}, ce qu'un sous-classement fournit sans processus
 * externe. Le cas nominal -- une vraie video dont la position disparait -- est
 * couvert par {@code EventVideoCarriesNoLocationMetadataTest}, qui lui emploie
 * ffmpeg.</p>
 */
class VideoIsNeverStoredWithLocationMetadataTest {

    /** La position de Douala, telle qu'un iPhone l'ecrit dans l'atome {@code ©xyz}. */
    private static final String DOUALA = "+04.0511-009.7679/";

    /*
     * Les collaborateurs sont SIMULES, pas sous-classes : `VideoMetadataScrubber`
     * est `final`, et l'ouvrir pour les besoins d'un test serait relacher la
     * production pour arranger le test. Mockito 5 sait simuler une classe finale.
     */
    private static VideoMetadataScrubber failingScrubber() {
        VideoMetadataScrubber scrubber = org.mockito.Mockito.mock(VideoMetadataScrubber.class);
        org.mockito.Mockito.when(scrubber.scrub(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Optional.empty());
        return scrubber;
    }

    private static VideoMetadataScrubber workingScrubber(Path result) {
        VideoMetadataScrubber scrubber = org.mockito.Mockito.mock(VideoMetadataScrubber.class);
        org.mockito.Mockito.when(scrubber.scrub(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Optional.of(result));
        return scrubber;
    }

    /** Une sonde qui rend des caracteristiques acceptables : H.264, 10 s. */
    private static com.yeyamo_mobile.api.media_service.application.VideoProbe acceptableProbe() {
        var probe = org.mockito.Mockito.mock(
                com.yeyamo_mobile.api.media_service.application.VideoProbe.class);
        /*
         * Le `Probe` est construit directement, et non par `VideoProbe.parse` : cette
         * derniere est de portee PAQUET, et l'elargir pour les besoins d'un test
         * serait relacher la production pour arranger le test. Le record, lui, est
         * public -- c'est le contrat prevu pour etre lu de l'exterieur.
         */
        org.mockito.Mockito.when(probe.probe(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Optional.of(
                        new com.yeyamo_mobile.api.media_service.application.VideoProbe.Probe(
                                1080, 1920, 10_000L, "h264", "aac")));
        return probe;
    }

    private static EventVideoGuard guard(VideoMetadataScrubber scrubber) {
        return new EventVideoGuard(acceptableProbe(), new EventVideoPolicy(60), scrubber, true);
    }

    /** Le point du test : un nettoyage qui echoue REFUSE l'envoi. */
    @Test
    @DisplayName("Un nettoyage qui echoue refuse l'envoi, il ne garde pas l'original")
    void afailedScrubRefusesTheUpload() {
        byte[] withLocation = taggedBytes();

        MediaException refused = assertThrows(MediaException.class,
                () -> guard(failingScrubber()).verifyAndScrub(MediaPayload.of(withLocation), "video/mp4"));

        assertEquals("VIDEO_PROCESSING_FAILED", refused.getCode());
        // Le message dit quoi faire, et ne contient ni chemin ni coordonnees.
        assertTrue(refused.getMessage().toLowerCase().contains("reessayez"), refused.getMessage());
        assertFalse(refused.getMessage().contains(DOUALA), "le message ne doit porter aucune position");
    }

    /**
     * Et surtout : rien de ce qui porte la position n'est rendu a l'appelant.
     *
     * <p>C'est la garantie qui compte. Un refus qui rendrait quand meme les octets
     * -- par un chemin de recuperation, par exemple -- ne protegerait rien.</p>
     */
    @Test
    @DisplayName("Aucun octet porteur de position n'est rendu quand le nettoyage echoue")
    void nothingCarryingAlocationIsEverReturned() {
        byte[] withLocation = taggedBytes();

        try {
            MediaPayload stored = guard(failingScrubber())
                    .verifyAndScrub(MediaPayload.of(withLocation), "video/mp4");
            // Si jamais un chemin rendait quelque chose, il ne doit pas porter la
            // position. L'assertion est ecrite ainsi pour que ce test reste juste
            // meme si la regle changeait un jour.
            assertFalse(readAll(stored).contains(DOUALA),
                    "des octets porteurs de position ont ete rendus");
        } catch (MediaException expected) {
            assertEquals("VIDEO_PROCESSING_FAILED", expected.getCode());
        }
    }

    /** Le chemin nominal reste intact : un nettoyage qui aboutit rend le propre. */
    @Test
    @DisplayName("Un nettoyage qui aboutit rend bien le fichier nettoye")
    void asuccessfulScrubReturnsTheCleanedFile() throws IOException {
        Path cleaned = Files.createTempFile("yeyamo-cleaned-", ".mp4");
        try {
            Files.write(cleaned, "sans position".getBytes(StandardCharsets.UTF_8));

            MediaPayload stored = guard(workingScrubber(cleaned))
                    .verifyAndScrub(MediaPayload.of(taggedBytes()), "video/mp4");

            assertFalse(readAll(stored).contains(DOUALA), "la position a survecu au nettoyage");
            assertEquals("sans position", readAll(stored));
        } finally {
            Files.deleteIfExists(cleaned);
        }
    }

    /**
     * La MINIATURE ne peut pas, elle non plus, porter la position.
     *
     * <p>Deux garanties, lues dans la source parce qu'elles tiennent a la forme du
     * code : la commande retire les metadonnees SANS CONDITION, et un echec LEVE au
     * lieu de retomber sur les octets d'origine. C'est le second point qui compte :
     * une vignette de repli fabriquee a partir du fichier brut rendrait la position
     * que la video, elle, ne porte plus.</p>
     */
    @Test
    @DisplayName("La miniature retire les metadonnees, et un echec ne retombe sur rien")
    void thethumbnailStripsMetadataAndNeverFallsBackToRawBytes() throws IOException {
        Path source = Path.of("src", "main", "java", "com", "yeyamo_mobile", "api", "media_service",
                "application", "thumbnail", "VideoThumbnailStrategy.java");
        String body = Files.readString(source, StandardCharsets.UTF_8);

        assertTrue(body.contains("\"-map_metadata\",\"-1\""),
                "la commande de vignette ne retire plus les metadonnees");
        assertTrue(body.contains("throw new IllegalStateException(\"FFmpeg could not generate video thumbnail\")"),
                "un echec de vignette ne leve plus");
        // Aucun repli sur les octets recus : ce serait la fuite.
        assertFalse(body.contains("return new Thumbnail(original"),
                "une vignette de repli fabriquee a partir des octets bruts est revenue");
    }

    /**
     * Le garde lui-meme ne laisse plus passer un original non nettoye.
     *
     * <p>Lu dans la source : le retour qui rendait {@code payload} apres un echec de
     * nettoyage ne doit pas revenir. Un test de comportement ne le verrait pas si
     * quelqu'un ajoutait un SECOND chemin de repli plus bas.</p>
     */
    @Test
    @DisplayName("Le garde ne rend plus l'original apres un echec de nettoyage")
    void theguardNoLongerReturnsTheOriginalAfterAfailedScrub() throws IOException {
        Path source = Path.of("src", "main", "java", "com", "yeyamo_mobile", "api", "media_service",
                "application", "video", "EventVideoGuard.java");
        String code = Files.readString(source, StandardCharsets.UTF_8).lines()
                .filter(line -> !line.strip().startsWith("*") && !line.strip().startsWith("//")
                        && !line.strip().startsWith("/*"))
                .reduce("", (left, right) -> left + "\n" + right);

        assertTrue(code.contains("VIDEO_PROCESSING_FAILED"), "le refus a disparu");
        assertFalse(code.contains("if (scrubbed.isEmpty()) {\n                return payload;"),
                "le retour de l'original apres un echec de nettoyage est revenu");
    }

    /** Des octets qui contiennent la position, comme un MOV d'iPhone. */
    private static byte[] taggedBytes() {
        return ("\u0000\u0000\u0000\u0018ftypmp42" + "udta\u00A9xyz" + DOUALA)
                .getBytes(StandardCharsets.ISO_8859_1);
    }

    private static String readAll(MediaPayload payload) {
        try (var bytes = payload.open()) {
            return new String(bytes.readAllBytes(), StandardCharsets.ISO_8859_1);
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }
}
