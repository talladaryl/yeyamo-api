package com.yeyamo_mobile.api.media_service.application;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.application.video.EventVideoPolicy;

/**
 * Partie 5 - le codec d'une video est verifie, et le refus dit quoi faire.
 *
 * <p><strong>Le defaut.</strong> Les iPhone filment en HEVC (H.265) par defaut
 * depuis iOS 11, et de nombreux telephones Android ne savent pas le decoder. Une
 * video HEVC etait acceptee telle quelle : elle s'affichait, chez une partie des
 * gens, comme un rectangle noir. Pas d'erreur, pas de message, rien a signaler.
 * Et le codec ne se devine pas depuis le conteneur -- un {@code .mp4} porte aussi
 * bien du H.264 que du HEVC ou de l'AV1 -- donc les octets magiques, qui ne
 * lisent que la boite {@code ftyp}, ne pouvaient pas l'attraper.</p>
 *
 * <p><strong>Pourquoi ce test vit dans le paquet {@code application}.</strong> Il
 * exerce aussi {@code VideoProbe.command}, {@code audioCommand} et {@code parse},
 * de portee PAQUET a dessein -- ce sont des details de la sonde, pas son contrat.
 * Les rendre publics pour un test aurait elargi une surface sans raison.</p>
 *
 * <p><strong>Aucun reencodage.</strong> On refuse, et on explique. Reencoder
 * 100 Mo prendrait des minutes de processeur et degraderait l'image.</p>
 */
class EventVideoCodecIsCheckedTest {

    private final EventVideoPolicy policy = new EventVideoPolicy(60);

    private static VideoProbe.Probe probe(String videoCodec, String audioCodec, Long durationMs) {
        return new VideoProbe.Probe(1080, 1920, durationMs, videoCodec, audioCodec);
    }

    @Test
    @DisplayName("H.264 avec de l'AAC passe")
    void h264WithAacIsAccepted() {
        assertDoesNotThrow(() -> policy.validate(probe("h264", "aac", 12_000L)));
    }

    /** Une video muette est un cas NORMAL, pas une anomalie. */
    @Test
    @DisplayName("H.264 sans aucun son passe aussi")
    void h264WithoutAudioIsAccepted() {
        assertDoesNotThrow(() -> policy.validate(probe("h264", null, 12_000L)));
        assertDoesNotThrow(() -> policy.validate(probe("h264", "", 12_000L)));
    }

    /**
     * Le cas qui a motive tout ce point.
     *
     * <p>Le message doit nommer HEVC et donner le chemin exact du reglage iPhone :
     * \u00ab codec non pris en charge \u00bb n'aide personne.</p>
     */
    @Test
    @DisplayName("HEVC est refuse, et le message dit quoi faire sur iPhone")
    void hevcIsRefusedWithActionableAdvice() {
        MediaException refused = assertThrows(MediaException.class,
                () -> policy.validate(probe("hevc", "aac", 12_000L)));

        assertEquals("EVENT_VIDEO_CODEC_UNSUPPORTED", refused.getCode());
        assertTrue(refused.getMessage().contains("HEVC"), refused.getMessage());
        assertTrue(refused.getMessage().contains("Plus compatible"),
                "le message doit nommer le reglage exact : " + refused.getMessage());
        assertTrue(refused.getMessage().contains("Réglages"), refused.getMessage());
    }

    @Test
    @DisplayName("h265, l'autre nom du meme codec, est refuse pareil")
    void h265IsRefusedTheSameWay() {
        MediaException refused = assertThrows(MediaException.class,
                () -> policy.validate(probe("h265", "aac", 12_000L)));
        assertTrue(refused.getMessage().contains("HEVC"));
    }

    /**
     * Le conteneur est regle par la regle de codec, sans regle supplementaire.
     *
     * <p>La consigne demande mp4 ou mov. Un WebM porte du VP8, du VP9 ou de l'AV1 ;
     * aucun n'est du H.264, donc tous tombent ici. Une regle de moins a tenir, et
     * aucune faille entre les deux.</p>
     */
    @Test
    @DisplayName("les codecs des conteneurs WebM et Matroska sont refuses")
    void webmCodecsAreRefused() {
        for (String codec : List.of("vp8", "vp9", "av1", "theora")) {
            MediaException refused = assertThrows(MediaException.class,
                    () -> policy.validate(probe(codec, "opus", 12_000L)),
                    codec + " devrait etre refuse");
            assertEquals("EVENT_VIDEO_CODEC_UNSUPPORTED", refused.getCode());
            assertTrue(refused.getMessage().contains("MP4") || refused.getMessage().contains("MOV"),
                    "le message doit nommer le format attendu : " + refused.getMessage());
        }
    }

    @Test
    @DisplayName("un son dans un format exotique est refuse, avec son propre message")
    void anExoticAudioCodecIsRefused() {
        MediaException refused = assertThrows(MediaException.class,
                () -> policy.validate(probe("h264", "opus", 12_000L)));

        assertEquals("EVENT_VIDEO_CODEC_UNSUPPORTED", refused.getCode());
        assertTrue(refused.getMessage().contains("bande son"), refused.getMessage());
    }

    @Test
    @DisplayName("mp3 passe : il se lit partout")
    void mp3IsAccepted() {
        assertDoesNotThrow(() -> policy.validate(probe("h264", "mp3", 12_000L)));
    }

    /**
     * Le choix assume : une sonde vide ne refuse RIEN.
     *
     * <p>ffprobe peut etre absent de l'image, expirer, ou ne rien comprendre au
     * fichier. Refuser a ce moment-la casserait tous les envois de video le jour
     * ou ffprobe tombe. La verification est une amelioration, pas un point de
     * passage obligatoire.</p>
     */
    @Test
    @DisplayName("une sonde vide ou sans codec laisse passer")
    void anEmptyProbeRefusesNothing() {
        assertDoesNotThrow(() -> policy.validate(null));
        assertDoesNotThrow(() -> policy.validate(probe(null, null, 12_000L)));
        assertDoesNotThrow(() -> policy.validate(probe("", null, 12_000L)));
    }

    @Test
    @DisplayName("la casse du nom de codec n'a pas d'importance")
    void codecNameCaseDoesNotMatter() {
        assertDoesNotThrow(() -> policy.validate(probe("H264", "AAC", 12_000L)));
        assertThrows(MediaException.class, () -> policy.validate(probe("HEVC", "AAC", 12_000L)));
    }

    /**
     * La commande ffprobe demande bien le codec.
     *
     * <p>Sans {@code codec_name}, toute cette politique serait aveugle et
     * laisserait tout passer -- en silence, puisqu'une sonde sans codec ne refuse
     * rien.</p>
     */
    @Test
    @DisplayName("ffprobe est interroge sur le codec, pour la video ET pour le son")
    void ffprobeIsAskedForTheCodec() {
        List<String> video = VideoProbe.command("ffprobe", java.nio.file.Path.of("a.mp4"));
        assertTrue(String.join(" ", video).contains("codec_name"),
                "la commande video doit demander codec_name : " + video);
        assertTrue(video.contains("v:0"));

        List<String> audio = VideoProbe.audioCommand("ffprobe", java.nio.file.Path.of("a.mp4"));
        assertTrue(String.join(" ", audio).contains("codec_name"));
        assertTrue(audio.contains("a:0"), "la commande audio doit viser le flux audio : " + audio);
    }

    /** L'analyse attribue le premier codec a la video, le second au son. */
    @Test
    @DisplayName("l'analyse distingue le codec video du codec audio")
    void parsingTellsVideoFromAudio() {
        VideoProbe.Probe parsed = VideoProbe.parse(
                "width=1920\nheight=1080\ncodec_name=h264\nduration=12.5\ncodec_name=aac")
                .orElseThrow();

        assertEquals("h264", parsed.videoCodec());
        assertEquals("aac", parsed.audioCodec());
        assertEquals(13L, parsed.durationSeconds());
    }
}
