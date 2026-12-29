package com.yeyamo_mobile.api.media_service.application;

import java.io.InputStream;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Garantit qu'un ffmpeg ou un ffprobe lance par media-service est TOUJOURS
 * recolte, quelle que soit la facon dont l'appel se termine (F0.3).
 *
 * <p><strong>Le defaut ferme.</strong> Les quatre endroits qui lancent un
 * processus -- la vignette d'une video, le nettoyage des metadonnees, la sonde de
 * codec et le reencodage audio -- suivaient tous le meme schema : lire le tube,
 * attendre la fin, et n'appeler {@code destroyForcibly()} que si le delai
 * expirait. Deux trous :</p>
 *
 * <ul>
 *   <li>Si la lecture du tube, la mesure du fichier ou une interruption levait
 *       une exception AVANT l'attente, le processus n'etait jamais tue : il
 *       continuait a tourner. Sur un conteneur a un coeur, un ffmpeg oublie
 *       mange tout le processeur du service -- et c'est media-service qui faisait
 *       deja attendre les autres.</li>
 *   <li>{@code destroyForcibly()} envoie le signal et rend la main aussitot. La
 *       methode retournait donc avant que l'enfant soit effectivement parti.</li>
 * </ul>
 *
 * <p>La JVM recolte bien ses propres enfants par son fil interne, une fois
 * qu'ils sont MORTS ; le probleme n'est pas la recolte, c'est qu'ils ne mouraient
 * pas. C'est ce que cette classe corrige.</p>
 */
public final class ProcessReaper {

    private static final Logger log = LoggerFactory.getLogger(ProcessReaper.class);

    /** Le temps laisse a un processus tue pour disparaitre vraiment. */
    private static final long GRACE_SECONDS = 2L;

    private ProcessReaper() {
    }

    /**
     * Tue le processus s'il vit encore, puis attend sa disparition.
     *
     * <p>A appeler depuis un bloc {@code finally} : un processus deja termine
     * normalement ne coute rien ici, et aucun chemin de sortie ne peut alors en
     * laisser un derriere lui.</p>
     *
     * <p>Ne leve jamais : c'est un nettoyage, et masquer l'exception d'origine
     * serait pire que de laisser filer un echec de nettoyage. Le journal ne porte
     * ni nom de fichier ni chemin, qui viennent de la personne.</p>
     */
    public static void reap(Process process) {
        if (process == null || !process.isAlive()) {
            return;
        }
        try {
            process.destroyForcibly();
            if (!process.waitFor(GRACE_SECONDS, TimeUnit.SECONDS)) {
                log.warn("event=MEDIA_PROCESS_STILL_ALIVE pid={}", process.pid());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException failure) {
            log.warn("event=MEDIA_PROCESS_REAP_FAILED reason={}",
                    failure.getClass().getSimpleName());
        }
    }

    /**
     * Draine la sortie du processus SUR UN AUTRE FIL, puis attend sa fin.
     *
     * <p><strong>Le defaut ferme, et c'est le plus grave des deux.</strong> Les
     * quatre lanceurs appelaient {@code readAllBytes()} AVANT
     * {@code waitFor(delai)}. Or {@code readAllBytes()} ne rend la main qu'a la
     * FERMETURE du tube, donc a la mort du processus. Le delai configure ne
     * s'appliquait qu'apres : un ffmpeg qui se bloque en gardant sa sortie
     * ouverte tenait le fil appelant indefiniment, quel que soit le reglage.
     * C'est ce qu'a montre le premier passage du test de recolte -- deux appels
     * d'une seconde de delai annonce ont dure soixante secondes chacun.</p>
     *
     * <p>Drainer sur un autre fil sert les deux besoins a la fois : le tube ne se
     * remplit jamais -- un processus bavard ne se bloque donc pas en ecriture --
     * et le fil appelant, lui, n'attend que {@code waitFor}, qui respecte le
     * delai. Le fil est VIRTUEL : il ne fait qu'attendre une entree-sortie.</p>
     *
     * <p>Au depassement, le processus est tue ICI, avant la fermeture de
     * l'executeur. L'ordre compte : interrompre un fil bloque en lecture sur un
     * tube ne le debloque pas ; c'est la fermeture du tube, provoquee par la mort
     * du processus, qui le libere. Tuer apres aurait fige la fermeture de
     * l'executeur.</p>
     *
     * @return la sortie capturee, ou vide si le delai a expire
     */
    public static Optional<byte[]> awaitWithOutput(Process process, Duration timeout)
            throws InterruptedException {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<byte[]> drain = executor.submit(() -> {
                try (InputStream merged = process.getInputStream()) {
                    return merged.readAllBytes();
                }
            });
            if (!process.waitFor(Math.max(1L, timeout.toSeconds()), TimeUnit.SECONDS)) {
                reap(process);
                drain.cancel(true);
                return Optional.empty();
            }
            try {
                return Optional.of(drain.get(GRACE_SECONDS, TimeUnit.SECONDS));
            } catch (ExecutionException | TimeoutException incomplete) {
                // La sortie n'a pas pu etre lue en entier. Ce n'est pas un echec du
                // processus, qui s'est bien termine : on rend une sortie vide, et
                // l'appelant decide sur le code de sortie.
                log.warn("event=MEDIA_PROCESS_OUTPUT_INCOMPLETE reason={}",
                        incomplete.getClass().getSimpleName());
                return Optional.of(new byte[0]);
            }
        }
    }
}
