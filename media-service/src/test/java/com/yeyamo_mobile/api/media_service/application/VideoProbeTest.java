package com.yeyamo_mobile.api.media_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * T2-D 3.1 - Ce que ffprobe dit, et comment c'est lu.
 *
 * <p>Deux choses sont verifiees ici : la lecture de la sortie de ffprobe, et la
 * FORME de la commande -- une liste d'arguments, un fichier local, jamais une
 * adresse. La seconde compte autant que la premiere : confier une adresse
 * distante a ffprobe lui ferait ouvrir ce que la donnee designe, et ffprobe
 * parle {@code file:} et {@code concat:} autant que http.</p>
 */
class VideoProbeTest {

    @Test
    @DisplayName("Largeur, hauteur et duree sont lues")
    void theDimensionsAndDurationAreRead() {
        Optional<VideoProbe.Probe> probe = VideoProbe.parse("""
                width=1920
                height=1080
                duration=12.500000
                """);

        assertTrue(probe.isPresent());
        assertEquals(1920, probe.get().width());
        assertEquals(1080, probe.get().height());
        assertEquals(12500L, probe.get().durationMs());
    }

    /**
     * Une video filmee telephone vertical : paysage au fichier, portrait a
     * l'ecran. C'est l'equivalent exact de l'orientation EXIF d'une photo.
     */
    @Test
    @DisplayName("Une rotation de 90 degres inverse les dimensions")
    void aQuarterTurnSwapsTheDimensions() {
        Optional<VideoProbe.Probe> probe = VideoProbe.parse("""
                width=1920
                height=1080
                rotation=-90
                duration=8
                """);

        assertTrue(probe.isPresent());
        assertEquals(1080, probe.get().width(), "la largeur affichee est celle d'apres rotation");
        assertEquals(1920, probe.get().height());
        assertEquals(8000L, probe.get().durationMs());
    }

    /** L'etiquette historique `rotate` dit la meme chose que `rotation`. */
    @Test
    @DisplayName("L'etiquette `rotate` est lue aussi")
    void theLegacyRotateTagIsReadToo() {
        Optional<VideoProbe.Probe> probe = VideoProbe.parse("width=1280\nheight=720\nrotate=270\n");

        assertTrue(probe.isPresent());
        assertEquals(720, probe.get().width());
        assertEquals(1280, probe.get().height());
    }

    /** Un demi-tour n'inverse rien. */
    @Test
    @DisplayName("Une rotation de 180 degres laisse les dimensions en place")
    void aHalfTurnKeepsTheDimensions() {
        Optional<VideoProbe.Probe> probe = VideoProbe.parse("width=1280\nheight=720\nrotate=180\n");

        assertTrue(probe.isPresent());
        assertEquals(1280, probe.get().width());
        assertEquals(720, probe.get().height());
    }

    /** Sans duree exploitable, les dimensions valent tout de meme. */
    @Test
    @DisplayName("Une duree « N/A » n'empeche pas de rendre les dimensions")
    void anUnknownDurationStillYieldsDimensions() {
        Optional<VideoProbe.Probe> probe = VideoProbe.parse("width=640\nheight=480\nduration=N/A\n");

        assertTrue(probe.isPresent());
        assertEquals(640, probe.get().width());
        assertEquals(null, probe.get().durationMs(), "une duree inconnue reste nulle, pas zero");
    }

    /** Sans dimensions, il n'y a rien a enregistrer. */
    @Test
    @DisplayName("Une sortie sans dimensions ne rend rien")
    void anOutputWithoutDimensionsYieldsNothing() {
        assertTrue(VideoProbe.parse("duration=10\n").isEmpty());
        assertTrue(VideoProbe.parse("width=0\nheight=0\n").isEmpty());
        assertTrue(VideoProbe.parse("").isEmpty());
        assertTrue(VideoProbe.parse(null).isEmpty());
    }

    /** Une cle inconnue d'une autre version de ffprobe est ignoree. */
    @Test
    @DisplayName("Les cles inconnues sont ignorees")
    void unknownKeysAreIgnored() {
        Optional<VideoProbe.Probe> probe = VideoProbe.parse(
                "codec_name=h264\nwidth=320\nheight=240\nnb_frames=300\n");

        assertTrue(probe.isPresent());
        assertEquals(320, probe.get().width());
    }

    /**
     * La commande est une LISTE, et le chemin en est le dernier element.
     *
     * <p>Aucun shell, donc aucun caractere d'un nom de fichier ne peut etre lu
     * comme une commande ; et le chemin n'est concatene a rien.</p>
     */
    @Test
    @DisplayName("La commande passe par des arguments separes, jamais par un shell")
    void theCommandIsAnArgumentList() {
        java.nio.file.Path file = java.nio.file.Path.of("/var/tmp/yeyamo-probe-1.bin");

        java.util.List<String> command = VideoProbe.command("ffprobe", file);

        assertEquals("ffprobe", command.get(0));
        assertEquals(file.toString(), command.get(command.size() - 1),
                "le chemin est le dernier argument, seul");
        assertTrue(command.contains("-v") && command.contains("error"),
                "ffprobe ne doit ecrire que ses erreurs");
        assertTrue(command.stream().noneMatch(argument -> argument.contains("http")),
                "aucune adresse distante n'est jamais passee a ffprobe");
        assertTrue(command.stream().noneMatch(argument -> argument.contains("&&")
                || argument.contains("|") || argument.contains(";")),
                "aucun argument ne porte de syntaxe de shell");
    }

    /** Un chemin inexistant ne lance aucun processus. */
    @Test
    @DisplayName("Un fichier absent n'est pas sonde")
    void aMissingFileIsNotProbed() {
        VideoProbe probe = new VideoProbe("ffprobe-not-installed", 10L);

        assertTrue(probe.probe(java.nio.file.Path.of("ce-fichier-n-existe-pas.bin")).isEmpty());
        assertTrue(probe.probe(null).isEmpty());
    }
}
