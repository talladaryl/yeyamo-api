package com.yeyamo_mobile.api.media_service.application.video;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.media_service.application.MediaPayload;
import com.yeyamo_mobile.api.media_service.application.VideoProbe;

/**
 * Les trois gestes a faire sur une video AVANT de la stocker (partie 5).
 *
 * <ol>
 *   <li>la sonder -- codec, duree ;</li>
 *   <li>refuser ce qui ne serait pas lisible par tout le monde ;</li>
 *   <li>lui retirer ses metadonnees, par remuxage.</li>
 * </ol>
 *
 * <p><strong>Pourquoi c'est SYNCHRONE, alors que la vignette ne l'est pas.</strong>
 * La vignette est une amelioration : son absence laisse une video lisible, donc
 * elle peut etre calculee apres coup, sur un fil virtuel. Un refus, lui, doit
 * arriver DANS la reponse -- une video acceptee puis declaree illisible dix
 * secondes plus tard n'a aucun sens pour la personne qui l'envoie. Et le retrait
 * des metadonnees doit se faire avant le stockage, sinon la position GPS part
 * dans R2 et y reste.</p>
 *
 * <p><strong>Ce que cela coute.</strong> ffprobe prend une fraction de seconde.
 * Le remuxage d'une video de 100 Mo prend une a deux secondes -- c'est une
 * recopie d'octets, pas un calcul. A comparer a la minute qu'a deja pris l'envoi
 * depuis un telephone camerounais : l'ajout est invisible.</p>
 *
 * <p><strong>Et si ffmpeg ou ffprobe manquent ?</strong> Rien ne se casse. La
 * sonde vide ne refuse rien, le remuxage rate garde l'original, et les deux
 * echecs sont journalises. C'est un choix assume : transformer une panne d'outil
 * en panne de la fonction serait pire que laisser passer une video non
 * nettoyee.</p>
 */
@Component
public class EventVideoGuard {

    private static final Logger log = LoggerFactory.getLogger(EventVideoGuard.class);

    private final VideoProbe probe;
    private final EventVideoPolicy policy;
    private final VideoMetadataScrubber scrubber;
    private final boolean enabled;

    /*
     * `@Autowired` est OBLIGATOIRE ici. Cette classe a DEUX constructeurs publics
     * -- celui-ci et celui des tests -- et Spring, devant ce choix, cherche alors
     * un constructeur sans argument. Il n'y en a pas : le contexte entier ne
     * demarrait plus, et sept tests d'integration de media-service tombaient d'un
     * coup. Ne pas la retirer.
     */
    @org.springframework.beans.factory.annotation.Autowired
    public EventVideoGuard(VideoProbe probe,
            @Value("${media.video.ffmpeg-path:ffmpeg}") String ffmpegPath,
            @Value("${media.video.ffmpeg-timeout-seconds:20}") long ffmpegTimeoutSeconds,
            @Value("${media.upload.max-video-duration-seconds:60}") long maxDurationSeconds,
            @Value("${media.video.guard-enabled:true}") boolean enabled) {
        this(probe, new EventVideoPolicy(maxDurationSeconds),
                new VideoMetadataScrubber(ffmpegPath, ffmpegTimeoutSeconds), enabled);
    }

    /** Pour les tests : les trois collaborateurs sont fournis directement. */
    public EventVideoGuard(VideoProbe probe, EventVideoPolicy policy,
            VideoMetadataScrubber scrubber, boolean enabled) {
        this.probe = probe;
        this.policy = policy;
        this.scrubber = scrubber;
        this.enabled = enabled;
    }

    /**
     * Verifie puis nettoie une video.
     *
     * @param payload les octets recus
     * @param contentType le type declare, deja valide par les octets magiques
     * @return les octets a stocker -- les memes si le nettoyage n'a pas abouti
     * @throws com.yeyamo_mobile.api.media_service.application.MediaException
     *   {@code EVENT_VIDEO_CODEC_UNSUPPORTED} ou {@code EVENT_VIDEO_TOO_LONG}
     */
    public MediaPayload verifyAndScrub(MediaPayload payload, String contentType) {
        if (!enabled || payload == null) {
            return payload;
        }
        Path source = null;
        boolean temporary = false;
        try {
            if (payload instanceof MediaPayload.OnDisk onDisk) {
                source = onDisk.file().toPath();
            } else {
                source = materialise(payload, contentType);
                temporary = source != null;
            }
            if (source == null) {
                return payload;
            }

            // 1 et 2 : sonder, puis refuser. `validate` LEVE, et c'est voulu :
            // l'exception remonte jusqu'au controleur, qui la rend en 400.
            policy.validate(probe.probe(source).orElse(null));

            // 3 : nettoyer. Un echec garde l'original, il ne refuse pas l'envoi.
            Optional<Path> scrubbed = scrubber.scrub(source);
            if (scrubbed.isEmpty()) {
                return payload;
            }
            log.info("event=VIDEO_METADATA_SCRUBBED bytesBefore={} bytesAfter={}",
                    payload.size(), sizeOf(scrubbed.get()));
            return MediaPayload.of(scrubbed.get().toFile());
        } finally {
            if (temporary && source != null) {
                deleteQuietly(source);
            }
        }
    }

    /**
     * Ecrit les octets en memoire dans un fichier temporaire.
     *
     * <p>ffprobe et ffmpeg lisent des FICHIERS. Le chemin en memoire n'est emprunte
     * que par l'ancienne API a {@code byte[]} -- la voie normale d'une video passe
     * deja par le disque ({@code streamedToDisk}) -- mais il doit marcher aussi,
     * sans quoi la verification dependrait du chemin emprunte.</p>
     */
    private Path materialise(MediaPayload payload, String contentType) {
        try {
            Path file = Files.createTempFile("yeyamo-video-", suffixFor(contentType));
            try (InputStream bytes = payload.open()) {
                Files.copy(bytes, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return file;
        } catch (IOException unavailable) {
            log.warn("event=VIDEO_GUARD_MATERIALISE_FAILED reason={}",
                    unavailable.getClass().getSimpleName());
            return null;
        }
    }

    /** L'extension guide le choix du muxer de ffmpeg. */
    static String suffixFor(String contentType) {
        return "video/quicktime".equalsIgnoreCase(contentType) ? ".mov" : ".mp4";
    }

    private static long sizeOf(Path file) {
        try {
            return Files.size(file);
        } catch (IOException unknown) {
            return -1L;
        }
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // Un fichier temporaire qui survit est un desagrement, pas une panne.
        }
    }
}
