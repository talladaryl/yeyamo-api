package com.yeyamo_mobile.api.catalog_service.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;


public interface SpringDataCatalogAssetRepository extends JpaRepository<CatalogAssetEntity, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<CatalogAssetEntity> {
    /**
     * L'identite d'origine des actifs, par CURSEUR (3b.2, incident du 27/12).
     *
     * <p>Une requete JPQL a CONSTRUCTEUR : elle ne charge aucune entite, donc
     * elle ne peut toucher aucune collection {@code LAZY}. C'est ce qui ferme le
     * defaut a la source -- {@code findAllById} chargeait l'entite, et le mappage
     * vers le domaine lisait {@code mediaIds} hors transaction.</p>
     *
     * <p>Le curseur est l'identifiant : un ordre TOTAL, donc une pagination
     * stable meme si des actifs sont crees pendant le parcours. {@code null}
     * demarre au debut.</p>
     */
    @Query("""
            select new com.yeyamo_mobile.api.catalog_service.application.projection.CatalogAssetReference(
                   a.id, a.source, a.externalId, cast(a.status as string),
                   a.countryCode, a.latitude, a.longitude)
              from CatalogAssetEntity a
             where (:cursor is null or a.id > :cursor)
               and (:source is null or a.source = :source)
             order by a.id
            """)
    List<com.yeyamo_mobile.api.catalog_service.application.projection.CatalogAssetReference> findReferencesAfter(
            @Param("cursor") UUID cursor,
            @Param("source") String source,
            org.springframework.data.domain.Pageable pageable);

    Optional<CatalogAssetEntity> findBySlug(String slug);
    Optional<CatalogAssetEntity> findBySourceAndExternalId(String source, String externalId);
    boolean existsBySlugAndIdNot(String slug, UUID id);

    @Query(value = """
            select * from catalog_assets a
            where a.status = 'PUBLISHED'
              and (:type is null or a.type = cast(:type as varchar))
              and (:categoryCode is null or a.category_code = :categoryCode)
              and ST_DWithin(a.location::geography,
                  ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326)::geography, :radiusMeters)
            order by ST_Distance(a.location::geography,
                  ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326)::geography)
            limit :limit
            """, nativeQuery = true)
    List<CatalogAssetEntity> findNearby(@Param("latitude") double latitude,
            @Param("longitude") double longitude, @Param("radiusMeters") double radiusMeters,
            @Param("type") String type, @Param("categoryCode") String categoryCode,
            @Param("limit") int limit);
}
