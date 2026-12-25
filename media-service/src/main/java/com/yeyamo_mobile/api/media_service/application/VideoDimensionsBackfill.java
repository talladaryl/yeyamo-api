package com.yeyamo_mobile.api.media_service.application;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.media_service.application.port.ObjectStoragePort;
import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
import com.yeyamo_mobile.api.media_service.domain.port.MediaRepository;

/**
 * Rattrapage des dimensions et de la duree des videos (T2-D 3.1).
 *
 * <p><strong>Ce qui manquait.</strong>
 * {@code VideoThumbnailStrategy.extract} rendait
 * {@code new Thumbnail(bytes, "image/jpeg", null, null, null)} : aucune video
 * n'a jamais eu de largeur, de hauteur ni de duree en base. Les nouvelles les
 * auront -- la vignette les porte desormais --, mais les videos deja en place,
 * elles, resteraient sans cadre juste. Ce rattrapage les mesure.</p>
 *
 * <p><strong>Il ne remplit QUE ce qui manque.</strong>
 * {@link MediaAsset#completeDimensions} refuse d'ecraser une valeur existante :
 * une dimension enregistree au televersement est la verite du fichier d'origine,
 * et ffprobe sur une copie re-telechargee n'a aucune raison d'etre plus juste.
 * Rien n'est supprime, rien n'est remis a zero.</p>
 *
 * <p><strong>Rejouable.</strong> Aucune trace de passage n'est posee, et c'est
 * voulu : la requete ne rend que les lignes encore incompletes, donc un second
 * demarrage ne refait rien de ce qui a reussi -- et il RETENTE ce qui a echoue,
 * ce qu'une trace de passage empecherait. Un fichier momentanement illisible a
 * ainsi sa deuxieme chance.</p>
 *
 * <p><strong>Un echec n'arrete rien.</strong> Ni les autres videos, ni le
 * demarrage du service : le travail se fait sur un fil a part, et chaque media
 * est traite dans son propre bloc.</p>
 *
 * <p><strong>Le journal ne dit que l'essentiel.</strong> L'identifiant du media
 * et un statut. Jamais d'adresse signee, jamais de chemin complet, jamais de nom
 * de fichier : un journal est lu par plus de monde qu'une base.</p>
 */
@Component
@ConditionalOnProperty(prefix = "media.video-dimensions", name = "backfill-on-startup",
        havingValue = "true", matchIfMissing = true)
public class VideoDimensionsBackfill implements ApplicationRunner {

    /** Les statuts ecrits au journal, et eux seuls. */
    static final String STATUS_OK = "OK";
    static final String STATUS_PROBE_FAILED = "ECHEC_FFPROBE";
    static final String STATUS_FILE_MISSING = "FICHIER_ABSENT";
    /** Deja complet a la relecture : une autre instance est passee avant. */
    static final String STATUS_ALREADY_COMPLETE = "DEJA_COMPLET";

    private static final Logger log = LoggerFactory.getLogger(VideoDimensionsBackfill.class);

    private final MediaRepository repository;
    private final ObjectStoragePort storage;
    private final VideoProbe probe;
    private final int batchSize;

    public VideoDimensionsBackfill(MediaRepository repository, ObjectStoragePort storage, VideoProbe probe,
            @Value("${media.video-dimensions.backfill-batch-size:50}") int batchSize) {
        this.repository = repository;
        this.storage = storage;
        this.probe = probe;
        this.batchSize = Math.max(1, batchSize);
    }

    /**
     * Sur un fil a part : une passe de ffprobe coute jusqu'a dix secondes par
     * video, et la sonde de demarrage du conteneur ne doit pas attendre le
     * rattrapage pour declarer le service pret.
     */
    @Override
    public void run(ApplicationArguments args) {
        Thread.ofVirtual().name("video-dimensions-backfill").start(this::backfill);
    }

    /** Visible pour les tests : le travail, sans le fil. */
    void backfill() {
        List<MediaAsset> incomplete;
        try {
            incomplete = repository.findMissingDimensions(MediaType.VIDEO, batchSize);
        } catch (RuntimeException unavailable) {
            // Une base indisponible au demarrage n'est pas l'affaire de ce
            // rattrapage : il repassera.
            log.warn("event=VIDEO_DIMENSIONS_BACKFILL_POSTPONED reason={}",
                    unavailable.getClass().getSimpleName());
            return;
        }
        if (incomplete.isEmpty()) {
            return;
        }
        int repaired = 0;
        for (MediaAsset media : incomplete) {
            if (measure(media)) {
                repaired++;
            }
        }
        log.info("event=VIDEO_DIMENSIONS_BACKFILL_DONE examined={} repaired={}", incomplete.size(), repaired);
    }

    /** Une video, de bout en bout. Ne leve jamais. */
    private boolean measure(MediaAsset media) {
        Path local = null;
        try {
            local = download(media.getStorageKey());
            if (local == null) {
                log.warn("event=VIDEO_DIMENSIONS_BACKFILL mediaId={} status={}",
                        media.getId(), STATUS_FILE_MISSING);
                return false;
            }
            Optional<VideoProbe.Probe> measured = probe.probe(local);
            if (measured.isEmpty()) {
                log.warn("event=VIDEO_DIMENSIONS_BACKFILL mediaId={} status={}",
                        media.getId(), STATUS_PROBE_FAILED);
                return false;
            }
            VideoProbe.Probe values = measured.get();
            // Relu depuis la base : une autre instance a pu passer entre-temps,
            // et c'est l'etat le plus recent qui decide de ce qui manque encore.
            MediaAsset fresh = repository.findById(media.getId()).orElse(media);
            if (!fresh.completeDimensions(values.width(), values.height(), values.durationMs())) {
                log.info("event=VIDEO_DIMENSIONS_BACKFILL mediaId={} status={}",
                        media.getId(), STATUS_ALREADY_COMPLETE);
                return false;
            }
            repository.save(fresh);
            log.info("event=VIDEO_DIMENSIONS_BACKFILL mediaId={} status={}", media.getId(), STATUS_OK);
            return true;
        } catch (RuntimeException failure) {
            log.warn("event=VIDEO_DIMENSIONS_BACKFILL mediaId={} status={} errorType={}",
                    media.getId(), STATUS_PROBE_FAILED, failure.getClass().getSimpleName());
            return false;
        } finally {
            deleteQuietly(local);
        }
    }

    /**
     * Le fichier, copie en local.
     *
     * <p>ffprobe ne recoit JAMAIS une adresse distante : il parle bien plus que
     * http, et une adresse choisie par la donnee lui ferait ouvrir ce qu'on
     * voudrait. La copie locale est la frontiere.</p>
     *
     * @return {@code null} quand l'objet n'est pas la
     */
    private Path download(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return null;
        }
        Path target = null;
        try {
            target = Files.createTempFile("yeyamo-probe-", ".bin");
            try (InputStream content = storage.open(storageKey).content()) {
                if (content == null) {
                    deleteQuietly(target);
                    return null;
                }
                Files.copy(content, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            if (Files.size(target) == 0L) {
                deleteQuietly(target);
                return null;
            }
            return target;
        } catch (Exception absent) {
            deleteQuietly(target);
            return null;
        }
    }

    private void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (Exception ignored) {
            // Un fichier temporaire qui resiste n'est pas l'affaire du rattrapage.
        }
    }
}
