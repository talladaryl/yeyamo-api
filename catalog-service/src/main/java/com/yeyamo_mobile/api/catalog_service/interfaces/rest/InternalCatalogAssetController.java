package com.yeyamo_mobile.api.catalog_service.interfaces.rest;

import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.catalog_service.application.projection.CatalogAssetReference;
import com.yeyamo_mobile.api.catalog_service.application.projection.CatalogAssetReferenceService;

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

    private final CatalogAssetReferenceService references;

    public InternalCatalogAssetController(CatalogAssetReferenceService references) {
        this.references = references;
    }

    /**
     * Une page d'identites d'origine, apres le curseur donne.
     *
     * <p><strong>Ce qui a change apres l'incident du 27/12.</strong> La premiere
     * version prenait une liste d'identifiants et passait par
     * {@code CatalogAssetRepository.findAllById} : elle chargeait donc des ENTITES,
     * et le mappage vers le domaine lisait {@code mediaIds} -- une
     * {@code @ElementCollection}, donc {@code LAZY} -- hors transaction. Catalog
     * rendait un 200 puis coupait sa reponse en pleine serialisation.</p>
     *
     * <p>Elle lit desormais une PROJECTION : {@code id}, {@code source},
     * {@code externalId} et le statut, et rien d'autre. Aucune entite n'est
     * chargee, donc aucune collection ne peut etre touchee.</p>
     *
     * <p>Le parcours se fait par CURSEUR sur l'identifiant -- un ordre total, donc
     * une pagination stable -- et non par une liste d'identifiants : une URL ne
     * doit pas porter deux cents UUID, et l'appelant n'a pas a savoir a l'avance
     * ce qu'il cherche.</p>
     *
     * <p>{@code nextCursor} est nul quand la page est la derniere : l'appelant
     * s'arrete la, sans avoir a compter.</p>
     */
    @GetMapping("/references")
    public ReferencePage references(
            @RequestParam(required = false) UUID cursor,
            @RequestParam(required = false) String source) {
        List<CatalogAssetReference> page = references.referencesAfter(cursor, source);
        UUID next = page.size() < CatalogAssetReferenceService.PAGE_SIZE || page.isEmpty()
                ? null
                : page.get(page.size() - 1).assetId();
        return new ReferencePage(page, next);
    }

    /** Une page, et de quoi demander la suivante. Immuable. */
    public record ReferencePage(List<CatalogAssetReference> items, UUID nextCursor) {}
}
