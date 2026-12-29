package com.yeyamo_mobile.api.media_service.application.video;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Retire les metadonnees d'une video, SANS la reencoder (partie 5).
 *
 * <p><strong>Ce qu'une video porte, et que personne n'imagine.</strong> Un
 * fichier filme au telephone embarque la POSITION exacte de la prise de vue, le
 * modele de l'appareil, et parfois le nom donne a l'appareil -- souvent le prenom
 * de son proprietaire. Dans un MOV d'iPhone, la position vit dans l'atome
 * {@code ©xyz} de la boite {@code udta}, sous une forme ISO 6709 :
 * {@code +04.0511-009.7679/}. Elle survit a toute copie du fichier.</p>
 *
 * <p>C'est le pendant exact de {@code ImageMetadataScrubber}, livre en phase 1
 * pour les photos. Une photo servie par YeYamo ne dit plus ou elle a ete prise ;
 * une video, jusqu'ici, le disait encore.</p>
 *
 * <p><strong>Remuxage, pas reencodage.</strong> {@code -c copy} recopie les flux
 * tels quels : les octets de l'image et du son ne sont pas touches, seule
 * l'enveloppe est reecrite. L'operation prend une fraction de seconde meme sur
 * 100 Mo, et la qualite est rigoureusement identique. {@code -map_metadata -1}
 * jette la totalite des metadonnees de l'entree ; {@code -map_chapters -1} jette
 * les chapitres, qui peuvent porter des titres.</p>
 *
 * <p><strong>Et si ffmpeg echoue ?</strong> La video d'ORIGINE est conservee. Ce
 * choix merite d'etre dit : il laisse passer une video avec ses metadonnees
 * plutot que de refuser l'envoi. L'inverse -- refuser -- transformerait une
 * panne de ffmpeg en panne de la fonction entiere, et l'echec est journalise pour
 * qu'on le voie. Le compromis est le meme que celui de
 * {@code VideoThumbnailStrategy}, qui laisse une video sans vignette plutot que
 * de rejeter l'envoi.</p>
 */
public final class VideoMetadataScrubber {

    private static final Logger log = LoggerFactory.getLogger(VideoMetadataScrubber.class);

    private final String executable;
    private final Duration timeout;

    public VideoMetadataScrubber(String executable, long timeoutSeconds) {
        this.executable = executable;
        this.timeout = Duration.ofSeconds(Math.min(120, Math.max(1, timeoutSeconds)));
    }

    /**
     * Rend un fichier sans metadonnees, ou vide si l'operation n'a pas abouti.
     *
     * <p>Le fichier rendu est NOUVEAU : c'est a l'appelant de le supprimer. Le
     * fichier d'entree n'est jamais modifie sur place -- une ecriture en place
     * laisserait, en cas d'interruption, une video a moitie reecrite et donc
     * illisible.</p>
     *
     * @param input une video deja validee par l'appelant
     * @return le fichier remuxe, ou {@code Optional.empty()} si ffmpeg est absent,
     *   echoue, expire, ou produit un fichier vide
     */
    public Optional<Path> scrub(Path input) {
        if (input == null || !Files.isRegularFile(input)) {
            return Optional.empty();
        }
        Path output = null;
        try {
            // Le suffixe compte : ffmpeg choisit le format de sortie d'apres
            // l'extension, et un `.tmp` le laisserait sans muxer.
            output = Files.createTempFile("yeyamo-scrubbed-", suffixOf(input));
            // `createTempFile` cree un fichier VIDE ; ffmpeg refuserait de
            // l'ecraser sans `-y`, que la commande porte.
            Process process = newProcess(command(executable, input, output));
            String stderr;
            try {
                // F0.3. Drainage sur un autre fil, delai respecte : voir
                // ProcessReaper.awaitWithOutput.
                java.util.Optional<byte[]> captured = com.yeyamo_mobile.api.media_service
                        .application.ProcessReaper.awaitWithOutput(process, timeout);
                if (captured.isEmpty()) {
                    log.warn("event=VIDEO_SCRUB_TIMEOUT seconds={}", timeout.toSeconds());
                    return discard(output);
                }
                stderr = new String(captured.get(), StandardCharsets.UTF_8);
            } finally {
                // Le `finally` couvre aussi toute sortie par exception, ou un
                // ffmpeg restait vivant.
                com.yeyamo_mobile.api.media_service.application.ProcessReaper.reap(process);
            }
            if (process.exitValue() != 0 || Files.size(output) == 0L) {
                // Le nom du fichier n'est PAS journalise : il vient de la personne.
                log.warn("event=VIDEO_SCRUB_FAILED exit={} stderrTail={}",
                        process.exitValue(), tail(stderr));
                return discard(output);
            }
            return Optional.of(output);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return discard(output);
        } catch (IOException | RuntimeException unavailable) {
            log.warn("event=VIDEO_SCRUB_UNAVAILABLE reason={}",
                    unavailable.getClass().getSimpleName());
            return discard(output);
        }
    }

    private static Optional<Path> discard(Path output) {
        if (output != null) {
            try {
                Files.deleteIfExists(output);
            } catch (IOException ignored) {
                // Un fichier temporaire qui survit est un desagrement, pas une panne.
            }
        }
        return Optional.empty();
    }

    /** Les 300 derniers caracteres de la sortie d'erreur, pour le journal. */
    private static String tail(String stderr) {
        if (stderr == null || stderr.isBlank()) {
            return "";
        }
        String single = stderr.replaceAll("\\R", " ").trim();
        return single.length() <= 300 ? single : single.substring(single.length() - 300);
    }

    /** {@code .mp4} ou {@code .mov}, pour que ffmpeg choisisse le bon muxer. */
    static String suffixOf(Path input) {
        String name = input.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        return name.endsWith(".mov") ? ".mov" : ".mp4";
    }

    /**
     * La commande, en arguments separes -- jamais par un shell.
     *
     * <p>Les drapeaux, un par un :</p>
     * <ul>
     *   <li>{@code -map_metadata -1} : jette TOUTES les metadonnees du conteneur,
     *       donc la boite {@code udta} d'un MOV et son atome {@code ©xyz} de
     *       position ;</li>
     *   <li>{@code -map_chapters -1} : jette les chapitres, qui portent des titres ;</li>
     *   <li>{@code -c copy} : recopie les flux sans les toucher. C'est ce qui fait
     *       que l'operation est instantanee et sans perte ;</li>
     *   <li>{@code -movflags +faststart} : remonte l'index en tete du fichier, ce
     *       qui permet de commencer la lecture sans tout telecharger -- utile sur
     *       un reseau mobile, et gratuit puisqu'on reecrit l'enveloppe de toute
     *       facon ;</li>
     *   <li>{@code -map 0} : garde tous les flux, video ET audio. Sans lui, ffmpeg
     *       n'en choisirait qu'un de chaque et pourrait laisser tomber une piste.</li>
     * </ul>
     */
    static List<String> command(String executable, Path input, Path output) {
        return List.of(executable,
                "-hide_banner",
                "-v", "error",
                "-y",
                "-i", input.toString(),
                "-map", "0",
                "-map_metadata", "-1",
                "-map_chapters", "-1",
                "-c", "copy",
                "-movflags", "+faststart",
                output.toString());
    }

    /** Point de couture pour les tests : ffmpeg n'est pas installe partout. */
    Process newProcess(List<String> command) throws IOException {
        return new ProcessBuilder(command).redirectErrorStream(true).start();
    }
}
