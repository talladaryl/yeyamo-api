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

    /**
     * Ce que ffprobe a su dire d'un fichier.
     *
     * <p><strong>Partie 5 : les deux codecs.</strong> Les iPhone filment en HEVC
     * par defaut, et de nombreux telephones Android ne le lisent pas. Une video
     * acceptee telle quelle serait donc invisible pour une partie des gens -- sans
     * message, sans erreur : un rectangle noir. Le codec ne se devine pas depuis
     * le conteneur, {@code .mp4} portant aussi bien du H.264 que du HEVC ou de
     * l'AV1 : il faut le lire.</p>
     *
     * @param videoCodec le nom ffprobe du codec video, par exemple {@code h264}
     *   ou {@code hevc} ; {@code null} si ffprobe ne l'a pas dit
     * @param audioCodec le nom du codec audio, ou {@code null} pour une video
     *   MUETTE -- ce qui est un cas normal, pas une anomalie
     */
    public record Probe(int width, int height, Long durationMs, String videoCodec, String audioCodec) {

        /** La duree en secondes, arrondie au superieur, ou {@code null}. */
        public Long durationSeconds() {
            return durationMs == null ? null : Math.max(1L, Math.round(durationMs / 1000d));
        }
    }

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
            String video = run(command(executable, file));
            if (video == null) {
                return Optional.empty();
            }
            /*
             * Partie 5 : un SECOND appel pour le flux audio. ffprobe ne sait pas
             * rendre deux flux differents en une passe avec `-select_streams`, et
             * tout demander d'un coup melangerait les cles -- on ne saurait plus
             * quel `codec_name` appartient a quoi. Deux appels, dans l'ordre, et
             * l'analyse prend le premier pour la video.
             *
             * Une video MUETTE est normale : `audio` vaut alors une chaine vide, et
             * `audioCodec` reste null. Ce n'est pas un echec de la sonde.
             */
            String audio = run(audioCommand(executable, file));
            return parse(video + "\n" + (audio == null ? "" : audio));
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
        String videoCodec = null;
        String audioCodec = null;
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
                /*
                 * Partie 5. Les deux flux sont sondes par deux appels, et leurs
                 * sorties sont concatenees : le premier `codec_name` rencontre est
                 * donc celui de la VIDEO, le second celui de l'audio. L'ordre est
                 * garanti par `probe`, pas par ffprobe.
                 */
                case "codec_name" -> {
                    if (videoCodec == null) {
                        videoCodec = value.toLowerCase(java.util.Locale.ROOT);
                    } else if (audioCodec == null) {
                        audioCodec = value.toLowerCase(java.util.Locale.ROOT);
                    }
                }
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
                durationMs,
                videoCodec,
                audioCodec));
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

    /**
     * Un appel a ffprobe, ou {@code null} s'il a echoue.
     *
     * <p>Extraite pour que les deux appels -- video puis audio -- partagent le
     * delai maximal, le drainage du tube et le traitement de l'echec.</p>
     */
    private String run(List<String> command) throws IOException, InterruptedException {
        Process process = newProcess(command);
        try {
            // F0.3. Le drainage se fait sur un autre fil et le delai est respecte :
            // voir ProcessReaper.awaitWithOutput. Lire le tube ici, comme avant,
            // revenait a attendre la mort du processus avant de poser le delai.
            java.util.Optional<byte[]> captured =
                    ProcessReaper.awaitWithOutput(process, timeout);
            if (captured.isEmpty()) {
                return null;
            }
            return process.exitValue() == 0
                    ? new String(captured.get(), StandardCharsets.UTF_8)
                    : null;
        } finally {
            // Le `finally` couvre AUSSI l'interruption et toute sortie par
            // exception, qui laissaient jusqu'ici un ffprobe vivant sur un
            // conteneur a un coeur.
            ProcessReaper.reap(process);
        }
    }

    /**
     * Le codec du premier flux AUDIO (partie 5).
     *
     * <p>Rend une sortie vide pour une video muette, et un code de sortie 0 : une
     * absence d'audio n'est pas une erreur.</p>
     */
    static List<String> audioCommand(String executable, Path file) {
        return List.of(executable,
                "-hide_banner",
                "-v", "error",
                "-select_streams", "a:0",
                "-show_entries", "stream=codec_name",
                "-of", "default=noprint_wrappers=1",
                file.toString());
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
                // Partie 5 : `codec_name` s'ajoute aux quatre informations
                // d'origine. Le flux audio est demande separement, plus bas :
                // `-select_streams v:0` ne rend que la video.
                "-show_entries", "stream=width,height,codec_name:stream_tags=rotate:stream_side_data=rotation:format=duration",
                "-of", "default=noprint_wrappers=1",
                file.toString());
    }
}
