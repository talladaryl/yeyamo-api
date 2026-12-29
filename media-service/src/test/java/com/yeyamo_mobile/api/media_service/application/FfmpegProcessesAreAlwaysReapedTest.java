package com.yeyamo_mobile.api.media_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * F0.3 - Aucun ffmpeg ni ffprobe ne survit a l'appel qui l'a lance.
 *
 * <p><strong>Ce que la production a montre.</strong> media-service tenait un
 * coeur entier en permanence et les envois d'image prenaient 10 a 11 s, ce qui a
 * directement cause le refus de creation de lieu du 28/12. Un processus de
 * transcodage oublie est l'explication la plus simple : sur un conteneur limite a
 * un coeur, un seul ffmpeg abandonne consomme tout ce que le service a.</p>
 *
 * <p><strong>Le processus de test n'est pas ffmpeg.</strong> ffmpeg n'est pas
 * installe partout ou ces tests tournent. On lance donc une JVM fille qui dort :
 * elle se comporte exactement comme un transcodage interminable, et elle est
 * disponible sur toutes les machines, puisque c'est la JVM courante.</p>
 */
class FfmpegProcessesAreAlwaysReapedTest {

    /**
     * Une JVM fille qui dort, l'equivalent d'un transcodage interminable.
     *
     * <p>Lancee par son nom de classe sur le chemin de classes du test ; pas de
     * fichier temporaire ni de dependance nouvelle.</p>
     */
    public static final class Sleeper {
        private Sleeper() {
        }

        public static void main(String[] args) throws InterruptedException {
            // Une minute : bien au-dela de tout delai utilise par ces tests.
            Thread.sleep(60_000L);
        }
    }

    private static Process sleeper() throws IOException {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        return new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                Sleeper.class.getName())
                .redirectErrorStream(true)
                .start();
    }

    @Test
    @DisplayName("Un processus encore vivant est tue et attendu")
    void aliveProcessIsKilledAndWaitedFor() throws Exception {
        Process process = sleeper();
        assertTrue(process.isAlive(), "la JVM fille devait demarrer");

        ProcessReaper.reap(process);

        // Pas seulement « le signal est parti » : il est VRAIMENT termine.
        assertFalse(process.isAlive(), "le processus a survecu a la recolte");
        assertTrue(process.waitFor(1, TimeUnit.SECONDS), "la recolte n'a pas attendu la fin");
    }

    /** Un processus deja termine ne doit rien declencher, ni lever. */
    @Test
    @DisplayName("Un processus deja termine traverse la recolte sans bruit")
    void anAlreadyFinishedProcessIsLeftAlone() throws Exception {
        Process process = sleeper();
        process.destroyForcibly();
        process.waitFor(5, TimeUnit.SECONDS);

        ProcessReaper.reap(process);

        assertFalse(process.isAlive());
    }

    /** Aucune exception sur une entree absente : c'est un nettoyage. */
    @Test
    @DisplayName("La recolte accepte l'absence de processus")
    void reapingNothingIsSafe() {
        ProcessReaper.reap(null);
    }

    /**
     * Le depassement de delai de la sonde ne laisse plus rien derriere lui.
     *
     * <p>C'est le chemin exact qui appelait {@code destroyForcibly()} sans jamais
     * attendre : la methode rendait la main avant que l'enfant soit parti.</p>
     */
    @Test
    @DisplayName("La sonde qui expire ne laisse aucun processus vivant")
    void theProbeLeavesNothingAliveOnTimeout() throws Exception {
        Path file = Files.createTempFile("yeyamo-probe-", ".mp4");
        Files.write(file, "pas une vraie video".getBytes(StandardCharsets.UTF_8));
        final Process[] spawned = new Process[1];
        try {
            VideoProbe probe = new VideoProbe("ffprobe", 1) {
                @Override
                Process newProcess(List<String> command) throws IOException {
                    spawned[0] = sleeper();
                    return spawned[0];
                }
            };

            long startedAt = System.nanoTime();
            Optional<VideoProbe.Probe> result = probe.probe(file);
            long elapsedSeconds = (System.nanoTime() - startedAt) / 1_000_000_000L;

            assertTrue(result.isEmpty(), "une sonde qui expire ne rend aucune dimension");
            assertFalse(spawned[0].isAlive(),
                    "un ffprobe oublie mange tout le processeur d'un conteneur a un coeur");
            /*
             * Le delai est de 1 s et la JVM fille dort 60 s. Avant la correction,
             * cet appel durait les 60 s : `readAllBytes()` attendait la fermeture
             * du tube, donc la mort du processus, AVANT que `waitFor(delai)` soit
             * seulement atteint. Le delai annonce ne servait a rien. Dix secondes
             * de marge couvrent le demarrage d'une JVM fille sur une machine
             * chargee, sans rien laisser passer de la minute d'avant.
             */
            assertTrue(elapsedSeconds < 10,
                    "le delai annonce n'est pas respecte : " + elapsedSeconds + " s pour 1 s demandee");
        } finally {
            Files.deleteIfExists(file);
            if (spawned[0] != null) {
                spawned[0].destroyForcibly();
            }
        }
    }

    /**
     * Les quatre endroits qui lancent un processus passent par la recolte.
     *
     * <p>Lu dans la source : un `finally` oublie sur un cinquieme chemin ne se
     * verrait pas autrement, et c'est precisement ce qui manquait.</p>
     */
    @Test
    @DisplayName("Les quatre lanceurs de processus recoltent dans un finally")
    void everyLauncherReapsInAFinally() throws IOException {
        List<String> sources = List.of(
                "application/VideoProbe.java",
                "application/video/VideoMetadataScrubber.java",
                "application/thumbnail/VideoThumbnailStrategy.java",
                "application/AudioTranscodingService.java");

        for (String relative : sources) {
            Path source = Path.of("src", "main", "java", "com", "yeyamo_mobile", "api",
                    "media_service").resolve(relative);
            String body = Files.readString(source, StandardCharsets.UTF_8);

            assertTrue(body.contains("ProcessReaper.reap("),
                    relative + " ne recolte pas son processus");
            assertTrue(body.contains("finally"),
                    relative + " ne recolte pas dans un finally");
            // L'appel isole a destroyForcibly ne couvrait pas les sorties par
            // exception : il ne doit plus rester nulle part sur ces chemins.
            assertEquals(0, countOutside(body),
                    relative + " appelle encore destroyForcibly hors de la recolte");
        }
    }

    /** Les appels a destroyForcibly restants, commentaires exclus. */
    private static int countOutside(String source) {
        int found = 0;
        for (String line : source.split("\n")) {
            String trimmed = line.strip();
            if (trimmed.startsWith("*") || trimmed.startsWith("//") || trimmed.startsWith("/*")) {
                continue;
            }
            if (trimmed.contains("destroyForcibly")) {
                found++;
            }
        }
        return found;
    }
}
