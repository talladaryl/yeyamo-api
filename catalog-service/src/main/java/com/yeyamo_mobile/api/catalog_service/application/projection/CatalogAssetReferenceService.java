package com.yeyamo_mobile.api.catalog_service.application.projection;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.catalog_service.infrastructure.persistence.SpringDataCatalogAssetRepository;

/**
 * L'identite d'origine des actifs, lue sans charger une seule entite (3b.2).
 *
 * <p><strong>L'incident du 27/12.</strong> La route interne appelait
 * {@code CatalogAssetRepository.findAllById}, dont l'adaptateur mappe chaque
 * entite vers le domaine ; ce mappage lit {@code mediaIds}
 * ({@code JpaCatalogAssetRepositoryAdapter:84}), une {@code @ElementCollection}
 * donc {@code LAZY}. Hors transaction, cela levait
 * {@code LazyInitializationException} pendant la serialisation : catalog a
 * journalise un 200 avec {@code durationMs=6415} puis coupe sa reponse, et le
 * rattrapage de discovery a echoue en {@code ResourceAccessException}.</p>
 *
 * <p><strong>Deux garde-fous, pas un.</strong> La requete est une projection a
 * constructeur -- aucune entite, donc aucune collection accessible -- ET la
 * methode est {@code @Transactional(readOnly = true)}. La projection seule
 * suffirait ; la transaction protege la lecture si quelqu'un remplace un jour la
 * requete par un chargement d'entite.</p>
 *
 * <p>{@code readOnly} dit aussi a Hibernate de ne garder aucun instantane pour la
 * detection de modifications : il n'y a rien a modifier ici.</p>
 */
@Service
public class CatalogAssetReferenceService {

    /** Une page : 200 lignes, comme le demande l'appelant du rattrapage. */
    public static final int PAGE_SIZE = 200;

    private final SpringDataCatalogAssetRepository assets;

    public CatalogAssetReferenceService(SpringDataCatalogAssetRepository assets) {
        this.assets = assets;
    }

    /**
     * Une page d'identites, apres le curseur donne.
     *
     * @param cursor le dernier identifiant deja vu, ou {@code null} pour commencer
     * @param source filtre facultatif sur la source, par exemple {@code place-service}
     */
    @Transactional(readOnly = true)
    public List<CatalogAssetReference> referencesAfter(UUID cursor, String source) {
        String filter = source == null || source.isBlank() ? null : source.trim();
        return assets.findReferencesAfter(cursor, filter, PageRequest.of(0, PAGE_SIZE));
    }
}
