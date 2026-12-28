package com.yeyamo_mobile.api.media_service.application.video;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Partie 5 - une video servie par YeYamo ne dit plus ou elle a ete filmee.
 *
 * <p><strong>Ce qui partait au stockage.</strong> La phase 1 a retire les
 * metadonnees des IMAGES ({@code ImageMetadataScrubber}). Les videos, elles,
 * arrivaient intactes dans R2. Un MOV filme a l'iPhone porte la position de la
 * prise de vue dans l'atome {@code ©xyz} de sa boite {@code udta}, en ISO 6709 --
 * {@code +04.0511-009.7679/} pour Douala -- plus la marque et le modele de
 * l'appareil, et parfois le nom que son proprietaire lui a donne.
 * {@code GET /api/v1/media/{id}/content} rendait tout cela a quiconque peut lire
 * le media.</p>
 *
 * <p><strong>Ce test emploie un VRAI fichier.</strong> Il en fabrique un avec
 * ffmpeg, porteur de coordonnees reelles, le fait passer par le nettoyeur, puis
 * verifie trois choses : que ffprobe ne trouve plus la position, que la chaine des
 * coordonnees est absente des OCTETS BRUTS -- une etiquette peut disparaitre de
 * l'index tout en restant dans le fichier --, et que le codec n'a pas bouge, donc
 * qu'il n'y a pas eu de reencodage.</p>
 *
 * <p><strong>Sans ffmpeg, il s'ignore.</strong> L'image de media-service le porte
 * ({@code media-service/Dockerfile:9-11}), mais pas toutes les machines. Le test
 * verifie alors la seule chose verifiable sans lui : que la commande construite
 * porte bien les drapeaux de retrait. Le marquer ignore plutot que vert evite de
 * croire a une garantie qu'on n'a pas.</p>
 */
class EventVideoCarriesNoLocationMetadataTest {

    /** Douala, en ISO 6709 -- la forme qu'un iPhone ecrit. */
    private static final String DOUALA = "+04.0511-009.7679/";
    /** Le fragment cherche dans les octets bruts. */
    private static final String COORDINATE_FRAGMENT = "04.0511";

    private static final String FFMPEG = "ffmpeg";
    private static final String FFPROBE = "ffprobe";

    @Test
    @DisplayName("la position, la marque et le modele disparaissent du fichier")
    void locationMakeAndModelAreRemoved(@TempDir Path directory) throws Exception {
        Assumptions.assumeTrue(toolAvailable(FFMPEG) && toolAvailable(FFPROBE),
                "ffmpeg et ffprobe sont absents de cette machine");

        Path original = directory.resolve("filme-au-telephone.mov");
        createVideoCarryingLocation(original);

        // L'original porte bien ce qu'on va retirer : sans cette verification, le
        // test passerait aussi sur un fichier qui n'a jamais rien porte.
        String before = formatTags(original);
        assertTrue(before.contains(DOUALA), "l'original doit porter la position : " + before);
        assertTrue(before.toLowerCase(Locale.ROOT).contains("iphone"),
                "l'original doit porter le modele : " + before);

        Optional<Path> scrubbed = new VideoMetadataScrubber(FFMPEG, 30).scrub(original);
        assertTrue(scrubbed.isPresent(), "le nettoyage aurait du aboutir");

        // 1. ffprobe ne trouve plus rien.
        String after = formatTags(scrubbed.get());
        assertFalse(after.contains(DOUALA), "la position a survecu : " + after);
        assertFalse(after.contains(COORDINATE_FRAGMENT), "un fragment de position a survecu : " + after);
        assertFalse(after.toLowerCase(Locale.ROOT).contains("iphone"), "le modele a survecu : " + after);
        assertFalse(after.toLowerCase(Locale.ROOT).contains("apple"), "la marque a survecu : " + after);

        // 2. Et les OCTETS non plus. Une etiquette peut disparaitre de l'index
        //    tout en restant ecrite quelque part dans le fichier.
        String bytes = new String(Files.readAllBytes(scrubbed.get()), StandardCharsets.ISO_8859_1);
        assertFalse(bytes.contains(COORDINATE_FRAGMENT),
                "les coordonnees sont encore dans les octets du fichier");
        assertFalse(bytes.contains("\u00a9xyz"),
                "l'atome de position est encore present dans le fichier");

        Files.deleteIfExists(scrubbed.get());
    }

    /**
     * Le nettoyage ne touche pas a l'image : c'est un remuxage, pas un reencodage.
     *
     * <p>Si cette verification tombait, cela voudrait dire qu'on depense des
     * minutes de processeur par envoi et qu'on degrade la video -- exactement ce
     * que la consigne interdit.</p>
     */
    @Test
    @DisplayName("le codec et les dimensions sont inchanges : aucun reencodage")
    void theStreamIsCopiedNotReEncoded(@TempDir Path directory) throws Exception {
        Assumptions.assumeTrue(toolAvailable(FFMPEG) && toolAvailable(FFPROBE),
                "ffmpeg et ffprobe sont absents de cette machine");

        Path original = directory.resolve("source.mov");
        createVideoCarryingLocation(original);
        Optional<Path> scrubbed = new VideoMetadataScrubber(FFMPEG, 30).scrub(original);
        assertTrue(scrubbed.isPresent());

        assertEquals(streamSummary(original), streamSummary(scrubbed.get()),
                "le flux video a change : il y a eu reencodage");
        assertTrue(streamSummary(scrubbed.get()).contains("codec_name=h264"));

        Files.deleteIfExists(scrubbed.get());
    }

    /**
     * Les drapeaux de la commande, verifiables sans ffmpeg.
     *
     * <p>C'est ce qui reste quand le test precedent s'ignore -- et c'est aussi la
     * garde contre un drapeau retire par inadvertance.</p>
     */
    @Test
    @DisplayName("la commande porte les drapeaux de retrait, et copie les flux")
    void thecommandCarriesTheStrippingFlags() {
        List<String> command = VideoMetadataScrubber.command(
                FFMPEG, Path.of("in.mov"), Path.of("out.mov"));
        String joined = String.join(" ", command);

        assertTrue(joined.contains("-map_metadata -1"), joined);
        assertTrue(joined.contains("-map_chapters -1"), joined);
        // `-c copy` : les octets de l'image et du son ne sont pas touches.
        assertTrue(joined.contains("-c copy"), joined);
        // `-map 0` : toutes les pistes sont gardees, son compris.
        assertTrue(joined.contains("-map 0"), joined);
        // Aucun encodeur n'est nomme : ce serait un reencodage.
        assertFalse(joined.contains("libx264"), joined);
        assertFalse(joined.contains("-crf"), joined);
    }

    @Test
    @DisplayName("l'extension de sortie suit celle de l'entree, pour le bon muxer")
    void theOutputSuffixFollowsTheInput() {
        assertEquals(".mov", VideoMetadataScrubber.suffixOf(Path.of("a/b/film.MOV")));
        assertEquals(".mp4", VideoMetadataScrubber.suffixOf(Path.of("a/b/film.mp4")));
        // Un nom sans extension connue part en mp4, le conteneur le plus courant.
        assertEquals(".mp4", VideoMetadataScrubber.suffixOf(Path.of("sans-extension")));
    }

    @Test
    @DisplayName("un fichier absent ne fait pas tomber le nettoyeur")
    void amissingFileIsHandled() {
        assertTrue(new VideoMetadataScrubber(FFMPEG, 5).scrub(null).isEmpty());
        assertTrue(new VideoMetadataScrubber(FFMPEG, 5)
                .scrub(Path.of("il-n-existe-pas.mov")).isEmpty());
    }

    /* ---------------- outillage ---------------- */

    /** Une video de deux secondes, en H.264, porteuse de coordonnees et d'un modele. */
    private static void createVideoCarryingLocation(Path target) throws Exception {
        int exit = run(List.of(FFMPEG, "-hide_banner", "-v", "error", "-y",
                "-f", "lavfi", "-i", "testsrc=duration=2:size=320x240:rate=15",
                "-c:v", "libx264", "-pix_fmt", "yuv420p",
                "-metadata", "location=" + DOUALA,
                "-metadata", "location-eng=" + DOUALA,
                "-metadata", "make=Apple",
                "-metadata", "model=iPhone 15 Pro",
                target.toString())).exit();
        assertEquals(0, exit, "ffmpeg n'a pas su fabriquer le fichier d'essai");
        assertTrue(Files.size(target) > 0);
    }

    private static String formatTags(Path file) throws Exception {
        return run(List.of(FFPROBE, "-hide_banner", "-v", "error",
                "-show_entries", "format_tags:stream_tags",
                "-of", "default=noprint_wrappers=1", file.toString())).output();
    }

    private static String streamSummary(Path file) throws Exception {
        return run(List.of(FFPROBE, "-hide_banner", "-v", "error",
                "-select_streams", "v:0",
                "-show_entries", "stream=codec_name,width,height,pix_fmt",
                "-of", "default=noprint_wrappers=1", file.toString())).output().trim();
    }

    private record Result(int exit, String output) { }

    private static Result run(List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        byte[] captured;
        try (InputStream merged = process.getInputStream()) {
            captured = merged.readAllBytes();
        }
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            return new Result(-1, "");
        }
        return new Result(process.exitValue(), new String(captured, StandardCharsets.UTF_8));
    }

    private static boolean toolAvailable(String tool) {
        try {
            return run(List.of(tool, "-version")).exit() == 0;
        } catch (IOException | InterruptedException absent) {
            if (absent instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }
}
