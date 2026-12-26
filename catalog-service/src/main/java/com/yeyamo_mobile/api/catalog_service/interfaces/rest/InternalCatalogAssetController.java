package com.yeyamo_mobile.api.catalog_service.interfaces.rest;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.catalog_service.domain.port.CatalogAssetRepository;

/**
 * L'identifiant d'ORIGINE d'un lot d'actifs du catalogue (3b.2).
 *
 * <p><strong>Pourquoi cette route existe.</strong> discovery-service indexe un
 * lieu sous {@code source_id = "catalog:<assetId>"} : l'identifiant du CATALOGUE.
 * Le mobile ouvrait donc {@code GET /api/v1/places/<assetId>} et recevait 404 --
 * « Hotel Mont Febe » porte {@code 0e6838f8} au catalogue et
 * {@code 30603b89} chez place-service. La migration V5 de discovery ajoute la
 * colonne {@code external_id}, mais un {@code ADD COLUMN} ne remplit rien, et le
 * rattrapage {@code place.publication_resync.v1} a deja tourne : il ne
 * republiera pas. Les documents deja indexes resteraient donc sans identifiant
 * d'origine. discovery doit pouvoir le relire chez son proprietaire.</p>
 *
 * <p><strong>Un LOT, et rien que l'identite.</strong> La reponse ne porte que
 * {@code assetId}, {@code source}, {@code externalId} et {@code status} : ni nom,
 * ni adresse, ni coordonnees. Le moins une route interne rend, le moins elle peut
 * fuiter -- et une projection n'a besoin de rien d'autre.</p>
 *
 * <p>Protegee par {@code InternalServiceTokenFilter}, qui exige
 * {@code X-Internal-Token} devant tout chemin {@code /internal/**}, declaree
 * {@code permitAll} dans {@code SecurityConfig} comme en H1.1, et absente des
 * routes de la passerelle.</p>
 */
@RestController
@RequestMapping("/internal/catalog/assets")
public class InternalCatalogAssetController {

    /** Au-dela, l'appelant pagine : une requete ne charge pas toute la table. */
    static final int MAX_ASSETS_PER_CALL = 200;

    private final CatalogAssetRepository assets;

    public InternalCatalogAssetController(CatalogAssetRepository assets) {
        this.assets = assets;
    }

    /**
     * L'identite d'origine des actifs demandes.
     *
     * <p>Un actif absent ne figure pas dans la reponse : l'appelant garde alors
     * sa valeur, et ne remplace rien par du vide.</p>
     */
    @GetMapping("/references")
    public List<AssetReferenceResponse> references(@RequestParam List<UUID> assetIds) {
        if (assetIds == null || assetIds.isEmpty()) {
            return List.of();
        }
        List<UUID> requested = assetIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .limit(MAX_ASSETS_PER_CALL)
                .toList();
        if (requested.isEmpty()) {
            return List.of();
        }
        return assets.findAllById(requested).stream()
                .map(asset -> new AssetReferenceResponse(asset.getId(), asset.getSource(),
                        asset.getExternalId(), asset.getStatus() == null ? null : asset.getStatus().name()))
                .toList();
    }

    public record AssetReferenceResponse(UUID assetId, String source, String externalId, String status) {}
}
