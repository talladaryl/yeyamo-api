package com.yeyamo_mobile.api.catalog_service.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;


public interface SpringDataCatalogAssetRepository extends JpaRepository<CatalogAssetEntity, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<CatalogAssetEntity> {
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
