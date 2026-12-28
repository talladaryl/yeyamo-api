package com.yeyamo_mobile.api.media_service.application.thumbnail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.yeyamo_mobile.api.media_service.application.thumbnail.ThumbnailStrategy.Thumbnail;

/**
 * Partie 5 - la vignette d'une video est fabriquee cote SERVEUR, vers 1 s, a la
 * proportion reelle, et sans metadonnees.
 *
 * <p><strong>Pourquoi cote serveur.</strong> Une vignette calculee par le
 * telephone obligerait a lui faire confiance sur le contenu de l'image, et
 * couterait un second envoi sur un reseau mobile. ffmpeg extrait une image en une
 * fraction de seconde dans le conteneur.</p>
 *
 * <p><strong>Vers 1 s, et pas a 0.</strong> La premiere image d'une video est
 * souvent noire -- l'obturateur n'est pas encore ouvert, ou la scene commence par
 * un fondu. {@code VideoThumbnailStrategy} vise donc {@code 00:00:01}, avec un
 * repli a 0 pour les clips plus courts que ce decalage : sans ce repli, une video
 * de huit dixiemes de seconde ne produirait AUCUNE image.</p>
 *
 * <p><strong>La proportion reelle.</strong> {@code scale=480:-2} fixe la largeur
 * et calcule la hauteur. Une video verticale donne donc une vignette verticale.
 * Un carre force aurait rogne ou deforme chaque video de telephone.</p>
 */
class EventVideoThumbnailIsGeneratedTest {

    private static final String FFMPEG = "ffmpeg";
    private static final String DOUALA = "+04.0511-009.7679/";

    /* ---------------- la commande, verifiable sans ffmpeg ---------------- */

    @Test
    @DisplayName("la commande vise 1 s, garde la proportion et retire les metadonnees")
    void theCommandSeeksToOneSecondAndStripsMetadata() {
        List<String> command = VideoThumbnailStrategy.command(
                FFMPEG, Path.of("in.mp4"), Path.of("out.jpg"), "00:00:01");
        String joined = String.join(" ", command);

        assertTrue(joined.contains("-ss 00:00:01"), joined);
        // `-ss` AVANT `-i` : positionnement par demultiplexage, donc instantane.
        assertTrue(command.indexOf("-ss") < command.indexOf("-i"),
                "le positionnement doit preceder l'entree : " + joined);
        assertTrue(joined.contains("-frames:v 1"), joined);
        // La hauteur est calculee : la proportion reelle est conservee.
        assertTrue(joined.contains("scale=480:-2"), joined);
        // Partie 5 : les metadonnees de la video ne doivent pas passer dans l'image.
        assertTrue(joined.contains("-map_metadata -1"),
                "la vignette doit etre nettoyee elle aussi : " + joined);
    }

    /* ---------------- le vrai fichier ---------------- */

    /**
     * Une video VERTICALE donne une vignette verticale.
     *
     * <p>C'est le cas de la quasi-totalite des videos de telephone, et celui qu'un
     * carre force abimerait.</p>
     */
    @Test
    @DisplayName("une video 9:16 donne une vignette 9:16 de 480 points de large")
    void averticalVideoKeepsItsProportion(@TempDir Path directory) throws Exception {
        Assumptions.assumeTrue(toolAvailable(FFMPEG), "ffmpeg est absent de cette machine");

        Path video = directory.resolve("verticale.mp4");
        createVideo(video, "1080x1920", 3);

        Thumbnail thumbnail = strategy().generate(video, "video/mp4");

        assertNotNull(thumbnail, "aucune vignette n'a ete produite");
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(thumbnail.bytes()));
        assertNotNull(image, "la vignette n'est pas une image lisible");
        assertEquals(480, image.getWidth(), "la largeur doit etre de 480 points");
        // 1080x1920 ramene a 480 de large donne 853 de haut, au multiple de 2 pres.
        assertTrue(Math.abs(image.getHeight() - 853) <= 2,
                "la proportion n'est pas conservee : " + image.getWidth() + "x" + image.getHeight());
    }

    @Test
    @DisplayName("une video horizontale aussi")
    void ahorizontalVideoKeepsItsProportion(@TempDir Path directory) throws Exception {
        Assumptions.assumeTrue(toolAvailable(FFMPEG), "ffmpeg est absent de cette machine");

        Path video = directory.resolve("horizontale.mp4");
        createVideo(video, "1920x1080", 3);

        BufferedImage image = ImageIO.read(new ByteArrayInputStream(
                strategy().generate(video, "video/mp4").bytes()));

        assertEquals(480, image.getWidth());
        assertTrue(Math.abs(image.getHeight() - 270) <= 2,
                image.getWidth() + "x" + image.getHeight());
    }

    /**
     * Le repli a l'offset 0 : sans lui, un clip tres court ne donnerait rien.
     *
     * <p>Chercher 1 s dans une video de huit dixiemes produit zero image, et
     * ffmpeg sort pourtant avec un code 0 : l'echec est SILENCIEUX. C'est pour cela
     * que la strategie verifie la taille du fichier produit, et pas seulement le
     * code de sortie.</p>
     */
    @Test
    @DisplayName("un clip plus court qu'une seconde donne quand meme une vignette")
    void avideoShorterThanOneSecondStillProducesAThumbnail(@TempDir Path directory) throws Exception {
        Assumptions.assumeTrue(toolAvailable(FFMPEG), "ffmpeg est absent de cette machine");

        Path video = directory.resolve("tres-courte.mp4");
        // 0,4 s : bien en deca du decalage de 1 s.
        createVideo(video, "720x1280", 0.4);

        Thumbnail thumbnail = strategy().generate(video, "video/mp4");

        assertNotNull(thumbnail, "le repli a l'offset 0 n'a pas joue");
        assertTrue(thumbnail.bytes().length > 0);
    }

    /**
     * La vignette d'une video geolocalisee ne porte pas la position.
     *
     * <p>Le cas exact que {@code -map_metadata -1} regle : la video d'origine porte
     * les coordonnees, et la vignette en est extraite AVANT le nettoyage de la
     * video. Sans ce drapeau, l'image les recopierait.</p>
     */
    @Test
    @DisplayName("la vignette d'une video geolocalisee ne porte aucune position")
    void thethumbnailOfAGeotaggedVideoCarriesNoLocation(@TempDir Path directory) throws Exception {
        Assumptions.assumeTrue(toolAvailable(FFMPEG), "ffmpeg est absent de cette machine");

        Path video = directory.resolve("geolocalisee.mov");
        createVideo(video, "720x1280", 3, "-metadata", "location=" + DOUALA,
                "-metadata", "make=Apple", "-metadata", "model=iPhone 15 Pro");

        Thumbnail thumbnail = strategy().generate(video, "video/quicktime");
        assertNotNull(thumbnail);

        String bytes = new String(thumbnail.bytes(), StandardCharsets.ISO_8859_1);
        assertFalse(bytes.contains("04.0511"), "la position a survecu dans la vignette");
        assertFalse(bytes.contains("iPhone"), "le modele a survecu dans la vignette");
        assertFalse(bytes.contains("Apple"), "la marque a survecu dans la vignette");
    }

    /** La vignette porte les dimensions et la duree de la video (T2-D 3.1). */
    @Test
    @DisplayName("la vignette porte les dimensions et la duree de la video")
    void thethumbnailCarriesTheVideoDimensionsAndDuration(@TempDir Path directory) throws Exception {
        Assumptions.assumeTrue(toolAvailable(FFMPEG) && toolAvailable("ffprobe"),
                "ffmpeg et ffprobe sont absents de cette machine");

        Path video = directory.resolve("mesuree.mp4");
        createVideo(video, "1080x1920", 3);

        VideoThumbnailStrategy strategy = strategy();
        strategy.setProbe(new com.yeyamo_mobile.api.media_service.application.VideoProbe("ffprobe", 10));
        Thumbnail thumbnail = strategy.generate(video, "video/mp4");

        assertEquals(1080, thumbnail.width(), "la largeur de la VIDEO, pas celle de la vignette");
        assertEquals(1920, thumbnail.height());
        assertNotNull(thumbnail.durationMs());
        assertTrue(thumbnail.durationMs() >= 2_500 && thumbnail.durationMs() <= 3_500,
                "duree mesuree : " + thumbnail.durationMs());
    }

    /* ---------------- outillage ---------------- */

    private static VideoThumbnailStrategy strategy() {
        return new VideoThumbnailStrategy(FFMPEG, 30);
    }

    private static void createVideo(Path target, String size, double seconds, String... extra)
            throws Exception {
        java.util.List<String> command = new java.util.ArrayList<>(List.of(
                FFMPEG, "-hide_banner", "-v", "error", "-y",
                "-f", "lavfi", "-i", "testsrc=duration=" + seconds + ":size=" + size + ":rate=15",
                "-c:v", "libx264", "-pix_fmt", "yuv420p"));
        command.addAll(List.of(extra));
        command.add(target.toString());

        assertEquals(0, run(command), "ffmpeg n'a pas su fabriquer la video d'essai");
        assertTrue(Files.size(target) > 0);
    }

    private static int run(List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try (InputStream merged = process.getInputStream()) {
            merged.readAllBytes();
        }
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            return -1;
        }
        return process.exitValue();
    }

    private static boolean toolAvailable(String tool) {
        try {
            return run(List.of(tool, "-version")) == 0;
        } catch (IOException | InterruptedException absent) {
            if (absent instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }
}
