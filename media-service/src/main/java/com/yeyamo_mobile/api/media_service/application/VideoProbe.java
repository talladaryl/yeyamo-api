package com.yeyamo_mobile.api.media_service.application;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Les dimensions et la duree d'une video, lues par ffprobe (T2-D 3.1).
 *
 * <p><strong>Pourquoi cette classe existe.</strong>
 * {@code VideoThumbnailStrategy} rendait {@code new Thumbnail(bytes,
 * "image/jpeg", null, null, null)} : AUCUNE video n'a jamais eu de largeur, de
 * hauteur ni de duree en base. Le fil ne pouvait donc pas calculer son cadre, et
 * toutes les videos tombaient sur le repli.</p>
 *
 * <p><strong>Ce qui est volontairement ferme.</strong></p>
 * <ul>
 *   <li>ffprobe est lance par {@link ProcessBuilder} avec une LISTE d'arguments,
 *       jamais par un shell : aucun caractere d'un nom de fichier ne peut etre
 *       interprete comme une commande.</li>
 *   <li>Seul un chemin LOCAL est accepte. Une adresse distante confiee a ffprobe
 *       ouvrirait une requete sortante choisie par la donnee -- et ffprobe parle
 *       bien plus que http : {@code file:}, {@code concat:} et quelques autres
 *       protocoles permettraient de lire des fichiers du conteneur.</li>
 *   <li>Un delai maximal : un fichier abime peut faire tourner ffprobe
 *       indefiniment.</li>
 * </ul>
 *
 * <p><strong>La rotation compte.</strong> Une video filmee telephone vertical
 * est souvent stockee en paysage avec une rotation de 90 degres dans ses
 * metadonnees -- exactement le probleme de l'orientation EXIF des photos. Les
 * dimensions rendues sont donc celles d'APRES rotation.</p>
 */
@Component
public class VideoProbe {

    /** Ce que ffprobe a su dire d'un fichier. */
    public record Probe(int width, int height, Long durationMs) { }

    private final String executable;
    private final Duration timeout;

    public VideoProbe(@Value("${media.video.ffprobe-path:ffprobe}") String executable,
            @Value("${media.video.ffprobe-timeout-seconds:10}") long seconds) {
        this.executable = executable;
        // Jamais plus de 60 s, quoi qu'on configure : au-dela, le rattrapage
        // deviendrait un blocage.
        this.timeout = Duration.ofSeconds(Math.min(60, Math.max(1, seconds)));
    }

    /**
     * Sonde un fichier LOCAL.
     *
     * @param file un fichier deja telecharge et verifie par l'appelant
     * @return vide si ffprobe est absent, echoue, expire, ou ne rend pas de
     *   dimensions exploitables -- jamais d'exception
     */
    public Optional<Probe> probe(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            Process process = newProcess(command(executable, file));
            String output;
            try (InputStream merged = process.getInputStream()) {
                // Le flux est vide pendant que le processus tourne : ffprobe qui
                // ecrirait plus que le tampon du tube resterait bloque sinon.
                byte[] captured = merged.readAllBytes();
                if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    return Optional.empty();
                }
                output = new String(captured, StandardCharsets.UTF_8);
            }
            if (process.exitValue() != 0) {
                return Optional.empty();
            }
            return parse(output);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (IOException | RuntimeException unavailable) {
            // ffprobe absent de l'image, ou refus du systeme : ce n'est pas une
            // panne du service, seulement une mesure qu'on ne fera pas.
            return Optional.empty();
        }
    }

    /**
     * La sortie de ffprobe, en lignes {@code cle=valeur}.
     *
     * <p>Les cles inconnues sont ignorees : une version differente de ffprobe
     * peut en ajouter, et cela ne doit rien casser.</p>
     */
    static Optional<Probe> parse(String output) {
        if (output == null || output.isBlank()) {
            return Optional.empty();
        }
        Integer width = null;
        Integer height = null;
        Long durationMs = null;
        int rotation = 0;
        for (String line : output.split("\\R")) {
            int separator = line.indexOf('=');
            if (separator <= 0) {
                continue;
            }
            String key = line.substring(0, separator).trim();
            String value = line.substring(separator + 1).trim();
            if (value.isEmpty() || "N/A".equals(value)) {
                continue;
            }
            switch (key) {
                case "width" -> width = parseInt(value);
                case "height" -> height = parseInt(value);
                case "duration" -> durationMs = parseDurationMs(value);
                // `rotate` est l'etiquette historique, `rotation` la donnee
                // laterale des fichiers recents : les deux disent la meme chose.
                case "rotate", "rotation" -> {
                    Integer degrees = parseInt(value);
                    if (degrees != null) {
                        rotation = Math.floorMod(degrees, 360);
                    }
                }
                default -> { }
            }
        }
        if (width == null || height == null || width <= 0 || height <= 0) {
            return Optional.empty();
        }
        boolean quarterTurn = rotation == 90 || rotation == 270;
        return Optional.of(new Probe(
                quarterTurn ? height : width,
                quarterTurn ? width : height,
                durationMs));
    }

    private static Integer parseInt(String value) {
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /** ffprobe rend la duree en secondes decimales. */
    private static Long parseDurationMs(String value) {
        try {
            double seconds = Double.parseDouble(value.trim());
            if (!Double.isFinite(seconds) || seconds <= 0) {
                return null;
            }
            return Math.round(seconds * 1000d);
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /** Point de couture pour les tests : ffprobe n'est pas installe partout. */
    Process newProcess(List<String> command) throws IOException {
        return new ProcessBuilder(command).redirectErrorStream(true).start();
    }

    /**
     * La commande, en arguments separes.
     *
     * <p>{@code -show_entries} demande exactement les quatre informations
     * utiles. Le chemin est le DERNIER argument et n'est jamais concatene a
     * autre chose.</p>
     */
    static List<String> command(String executable, Path file) {
        return List.of(executable,
                "-hide_banner",
                "-v", "error",
                "-select_streams", "v:0",
                "-show_entries", "stream=width,height:stream_tags=rotate:stream_side_data=rotation:format=duration",
                "-of", "default=noprint_wrappers=1",
                file.toString());
    }
}
