package com.yeyamo_mobile.api.media_service.application;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.media_service.application.port.ObjectStoragePort;
import com.yeyamo_mobile.api.media_service.infrastructure.persistence.MediaEntity;
import com.yeyamo_mobile.api.media_service.infrastructure.persistence.SpringMediaRepository;

/**
 * L'effacement des medias d'un compte supprime.
 *
 * <p>Ce service n'a <strong>pas</strong> de masquage : un media n'est jamais lu
 * seul, il l'est toujours a travers une publication, un commentaire ou un
 * profil -- et ce sont ces porteurs qui sont masques, dans content-service,
 * interaction-service et user-service. Cacher les octets en plus n'ajouterait
 * rien et casserait la restitution a la reactivation. Seul
 * {@code user.deleted} agit donc ici.</p>
 *
 * <p>Deux temps par media : la ligne passe a DELETED (suppression douce, comme
 * le reste du service), puis l'objet est retire du stockage -- disque local ou
 * R2, selon l'adaptateur route. L'echec d'un retrait d'objet n'arrete pas le
 * lot : la ligne reste marquee supprimee, et l'objet orphelin est signale.</p>
 *
 * <p><strong>Ce qui est conserve</strong> : les documents a valeur legale
 * ({@code CERTIFICATE_DOCUMENT}), qui servent de preuve d'authenticite a
 * l'acheteur d'une oeuvre et sont references par
 * {@code authenticity_evidence}.</p>
 */
@Service
public class AccountLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(AccountLifecycleService.class);

    private final SpringMediaRepository media;
    private final ObjectStoragePort storage;

    public AccountLifecycleService(SpringMediaRepository media, ObjectStoragePort storage) {
        this.media = Objects.requireNonNull(media, "SpringMediaRepository est requis");
        this.storage = Objects.requireNonNull(storage, "ObjectStoragePort est requis");
    }

    /**
     * Efface les medias de cette personne.
     *
     * <p>Rejouable : un media deja DELETED n'est plus rendu par
     * {@code findErasableByOwner}, donc un second passage ne fait rien.</p>
     *
     * @return le nombre de medias effaces par cet appel
     */
    @Transactional
    public int erase(String ownerId) {
        if (ownerId == null || ownerId.isBlank()) return 0;

        List<MediaEntity> erasable = media.findErasableByOwner(ownerId);
        int removedObjects = 0;
        for (MediaEntity entity : erasable) {
            entity.setStatus(com.yeyamo_mobile.api.media_service.domain.model.MediaStatus.DELETED);
            entity.setDeletedAt(Instant.now());
            entity.setUpdatedAt(entity.getDeletedAt());
            media.save(entity);
            if (deleteObject(entity.getStorageKey())) removedObjects++;
            // La vignette est un objet distinct, avec sa propre cle.
            deleteObject(entity.getThumbnailKey());
        }

        long keptLegal = media.countLegalDocumentsOf(ownerId);
        log.info("event=MEDIA_ACCOUNT_ERASED ownerId={} media={} objects={} keptLegalDocuments={}",
                ownerId, erasable.size(), removedObjects, keptLegal);
        if (keptLegal > 0) {
            // Signale, parce que c'est une exception assumee a l'effacement.
            log.warn("event=MEDIA_LEGAL_DOCUMENTS_KEPT ownerId={} count={}", ownerId, keptLegal);
        }
        return erasable.size();
    }

    /**
     * Retire un objet du stockage, sans laisser son echec arreter le lot.
     *
     * <p>Un objet absent ou un stockage indisponible ne doit pas empecher les
     * medias suivants d'etre effaces : la ligne est deja marquee supprimee, et
     * l'objet orphelin est journalise pour un nettoyage ulterieur.</p>
     */
    private boolean deleteObject(String key) {
        if (key == null || key.isBlank()) return false;
        try {
            storage.delete(key);
            return true;
        } catch (RuntimeException failure) {
            log.error("event=MEDIA_OBJECT_DELETE_FAILED reason={}", failure.getClass().getSimpleName());
            return false;
        }
    }
}
