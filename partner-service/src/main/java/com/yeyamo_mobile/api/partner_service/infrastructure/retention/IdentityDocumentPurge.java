package com.yeyamo_mobile.api.partner_service.infrastructure.retention;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.partner_service.application.port.DocumentStoragePort;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.PartnerDocumentEntity;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.SpringPartnerDocumentRepository;

/**
 * Efface le FICHIER d'une piece d'identite 90 jours apres la decision (F6.2).
 *
 * <p><strong>Ce que cela ferme.</strong> La carte nationale ou le passeport du
 * responsable restait sur le disque pour toujours, bien apres que le dossier ait
 * ete approuve ou refuse. C'est la donnee la plus sensible que ce service
 * detienne, et plus rien n'en justifiait la conservation une fois la decision
 * prise.</p>
 *
 * <p><strong>Ce qui est conserve, et c'est voulu.</strong> Le TYPE de piece, la
 * FACE, la DATE de depot et le RESULTAT du dossier. Une verification d'identite
 * doit pouvoir etre prouvee des annees plus tard ; c'est le fichier qui n'a plus
 * de raison d'exister, pas la trace de son examen.</p>
 *
 * <p><strong>Sure a plusieurs instances.</strong> Deux instances balaient en meme
 * temps. La revendication est une mise a jour CONDITIONNELLE
 * ({@code purged_at IS NULL}), donc atomique : une seule instance en recoit
 * {@code 1}, et c'est elle qui efface. La base est l'arbitre -- aucune table de
 * verrou, aucune coordination, rien a deployer de plus.</p>
 *
 * <p><strong>Idempotente.</strong> Une piece deja effacee ne ressort pas de la
 * requete. Et si l'effacement echoue, la revendication est RENDUE : un prochain
 * passage reprendra la piece, au lieu de laisser une ligne marquee effacee avec
 * son fichier toujours la -- le pire des deux mondes.</p>
 *
 * <p>Journal : un compte et un identifiant technique. Jamais un nom, jamais un
 * numero de piece, jamais un chemin de stockage.</p>
 */
@Component
public class IdentityDocumentPurge {

    /** Le delai du cahier : 90 jours apres la decision. */
    static final Duration RETENTION = Duration.ofDays(90);

    /**
     * Combien de pieces par passage.
     *
     * <p>Borne volontaire : un balayage ne doit pas tenir une transaction
     * ouverte sur des milliers de lignes, ni saturer le stockage de suppressions.
     * Le reste part au passage suivant.</p>
     */
    static final int BATCH = 200;

    private static final Logger log = LoggerFactory.getLogger(IdentityDocumentPurge.class);

    private final SpringPartnerDocumentRepository documents;
    private final DocumentStoragePort storage;
    private final boolean enabled;

    public IdentityDocumentPurge(SpringPartnerDocumentRepository documents, DocumentStoragePort storage,
            @Value("${yeyamo.partners.identity-retention.enabled:true}") boolean enabled) {
        this.documents = documents;
        this.storage = storage;
        this.enabled = enabled;
    }

    /**
     * Un passage par heure.
     *
     * <p>Le delai est de 90 JOURS : la precision horaire est largement suffisante,
     * et une cadence plus serree ne ferait que relire une table pour rien.</p>
     */
    @Scheduled(fixedDelayString = "${yeyamo.partners.identity-retention.interval-ms:3600000}",
            initialDelayString = "${yeyamo.partners.identity-retention.initial-delay-ms:60000}")
    public void sweep() {
        if (!enabled) {
            return;
        }
        try {
            int purged = purgeOnce(Instant.now());
            if (purged > 0) {
                log.info("event=PARTNER_IDENTITY_DOCUMENTS_PURGED count={}", purged);
            }
        } catch (RuntimeException failure) {
            // Un balayage qui echoue ne doit pas arreter le planificateur : le
            // prochain passage reprendra, et rien n'a ete marque entre-temps.
            log.warn("event=PARTNER_IDENTITY_PURGE_FAILED reason={}", failure.getClass().getSimpleName());
        }
    }

    /**
     * Le travail, sans le planificateur. Visible pour les tests.
     *
     * @param now l'instant de reference, pour que le test n'attende pas 90 jours
     * @return le nombre de fichiers reellement effaces
     */
    @Transactional
    public int purgeOnce(Instant now) {
        if (!enabled) {
            return 0;
        }
        Instant deadline = now.minus(RETENTION);
        List<PartnerDocumentEntity> candidates = documents.findIdentityDocumentsToPurge(deadline, BATCH);
        int purged = 0;
        for (PartnerDocumentEntity document : candidates) {
            String storageKey = document.getStorageKey();
            // La revendication d'abord : sans elle, deux instances effaceraient le
            // meme fichier et la seconde journaliserait une erreur pour un fichier
            // deja parti.
            if (documents.claimForPurge(document.getId(), now) != 1) {
                continue;
            }
            try {
                storage.delete(storageKey);
                purged++;
            } catch (IOException | RuntimeException failure) {
                /*
                 * L'effacement a echoue : on REND la piece. Sans cela, la ligne
                 * resterait marquee effacee alors que le fichier existe toujours,
                 * et plus personne ne reprendrait le travail.
                 */
                documents.releaseClaim(document.getId(), storageKey);
                log.warn("event=PARTNER_IDENTITY_PURGE_FILE_FAILED documentId={} reason={}",
                        document.getId(), failure.getClass().getSimpleName());
            }
        }
        return purged;
    }
}
