package com.yeyamo_mobile.api.place_service.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.yeyamo_mobile.api.place_service.dto.InternalPlaceSummary;
import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.Place;

public interface PlaceRepository extends JpaRepository<Place, UUID>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Place> {

    /**
     * La ville et la couverture de plusieurs lieux, en UNE requete (F1.4).
     *
     * <p><strong>Pourquoi du SQL natif.</strong> La couverture est « le media de
     * plus petit {@code display_order} pour ce lieu ». JPQL ne sait pas exprimer
     * un {@code LIMIT} dans une sous-requete de facon portable ;
     * {@code DISTINCT ON} de PostgreSQL le dit en une ligne, et ce depot emploie
     * deja du SQL natif pour la recherche de proximite (PostGIS).</p>
     *
     * <p><strong>Pourquoi {@code media_id} et pas {@code url}.</strong> Une URL
     * signee expire ; l'identifiant non. C'est lui que le mobile donne a
     * media-service pour obtenir une vignette, qui est la seule chose qu'une
     * carte affiche.</p>
     *
     * <p>Un lieu sans media, ou dont la premiere image n'a pas d'identifiant,
     * rend {@code null} en troisieme colonne -- la carte retombe alors sur son
     * repli plat, ce qui est le comportement voulu.</p>
     *
     * <p>Une liste vide ne doit PAS atteindre cette requete : {@code IN ()} est
     * invalide en SQL. L'appelant s'en garde.</p>
     */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT p.id AS place_id,
                   c.name AS city_name,
                   m.media_id AS cover_media_id
            FROM places p
            /*
             * G0.3. La jointure se fait sur `city_id_uuid` DES DEUX COTES.
             *
             * `cities` porte deux identites : `id BIGSERIAL PRIMARY KEY` de
             * V1, et `city_id_uuid UUID` ajoutee par V5, qui est celle que
             * l'entite `City` declare en `@Id` et celle que `places` reference
             * (`Place.city` pointe `@JoinColumn(name = "city_id_uuid")`).
             * Comparer `c.id` a `p.city_id_uuid` revenait donc a comparer un
             * bigint a un uuid : PostgreSQL rend
             * `42883 operator does not exist: bigint = uuid`, et la `Position:
             * 126` de la trace tombe exactement sur ce signe egal. C'est le 500
             * de GET /places/nearby, et aussi celui du listing par ville, qui
             * passe par la meme projection.
             */
            JOIN cities c ON c.city_id_uuid = p.city_id_uuid
            LEFT JOIN LATERAL (
                SELECT pm.media_id
                FROM place_media pm
                WHERE pm.place_id = p.id
                ORDER BY pm.display_order ASC, pm.id ASC
                LIMIT 1
            ) m ON TRUE
            WHERE p.id IN (:ids)
            """, nativeQuery = true)
    java.util.List<Object[]> findCardFieldsByIds(@org.springframework.data.repository.query.Param("ids") java.util.Collection<UUID> ids);

    /**
     * Le lieu deja cree sous cette cle de tentative (F0.2).
     *
     * <p>Interroge AVANT toute ecriture : c'est ce qui rend un second envoi
     * inoffensif. La cle est portee par le COMPTE partenaire, pas globale.</p>
     */
    java.util.Optional<Place> findByPartnerIdAndIdempotencyKey(UUID partnerId, String idempotencyKey);

    Optional<Place> findBySlug(String slug);

    /**
     * Le resume interne d'un lieu, en UNE requete, sans entite.
     *
     * <p>Projection a constructeur : la jointure sur {@code city} est faite par la
     * requete, donc le nom de la ville est deja la quand la methode rend la main.
     * Plus aucun mandataire LAZY ne sort de la session -- le defaut de catalog du
     * 27/12, reproduit ici sur {@code Place.city}.</p>
     *
     * <p>{@code LEFT JOIN} alors que {@code Place.city} est {@code optional = false} :
     * une ligne sans ville serait une anomalie de donnees, pas une raison de ne rien
     * rendre du tout a event-service.</p>
     */
    @Query("""
            SELECT new com.yeyamo_mobile.api.place_service.dto.InternalPlaceSummary(
                   p.id, p.name, p.address, c.name, p.countryCode,
                   p.latitude, p.longitude, cast(p.status as string), p.partnerId)
            FROM Place p
            LEFT JOIN p.city c
            WHERE p.id = :id
            """)
    Optional<InternalPlaceSummary> findInternalSummaryById(@Param("id") UUID id);

    @Query("""
            SELECT p FROM Place p
            JOIN FETCH p.region
            JOIN FETCH p.city
            LEFT JOIN FETCH p.district
            LEFT JOIN FETCH p.category
            WHERE p.id = :id
            """)
    Optional<Place> findDetailedById(@Param("id") UUID id);

    @Query("""
            SELECT p FROM Place p
            JOIN FETCH p.region r
            JOIN FETCH p.city
            LEFT JOIN FETCH p.district
            LEFT JOIN FETCH p.category
            WHERE r.slug = :slug AND p.status = :status
            ORDER BY p.name ASC
            """)
    List<Place> findByRegionSlug(@Param("slug") String slug, @Param("status") PlaceStatus status);

    @Query("""
            SELECT p FROM Place p
            JOIN FETCH p.region
            JOIN FETCH p.city
            LEFT JOIN FETCH p.district
            LEFT JOIN FETCH p.category
            WHERE p.city.id = :cityId AND p.status = :status
            ORDER BY p.name ASC
            """)
    List<Place> findByCityId(@Param("cityId") UUID cityId, @Param("status") PlaceStatus status);

    @Query(value = """
            SELECT p.* FROM places p
            WHERE ST_DWithin(
                p.location::geography,
                ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography,
                :radiusMeters
            )
            AND p.status = 'PUBLISHED'
            AND (:categoryId IS NULL OR p.category_id = :categoryId)
            ORDER BY ST_Distance(
                p.location::geography,
                ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography
            )
            LIMIT :limit
            """, nativeQuery = true)
    List<Place> findNearby(
            @Param("lat") double latitude,
            @Param("lng") double longitude,
            @Param("radiusMeters") double radiusMeters,
            @Param("categoryId") Long categoryId,
            @Param("limit") int limit
    );

    /**
     * Les lieux dans ce statut, pour le rattrapage de publication (T2-B 1.6).
     *
     * <p>Non pagine : le rattrapage ne part qu'une fois, et le nombre de
     * brouillons est de l'ordre de quelques unites -- la production en comptait
     * un seul au moment du lot.</p>
     */
    List<Place> findByStatus(PlaceStatus status);

    boolean existsBySlug(String slug);
    boolean existsByRegionId(Long id);
    boolean existsByCityId(UUID id);
    boolean existsByDistrictId(Long id);
    boolean existsByCategoryId(Long id);

    @Query("""
            SELECT p FROM Place p
            WHERE lower(trim(p.name)) = :normalizedName
               OR lower(trim(coalesce(p.address, ''))) = :normalizedAddress
            """)
    List<Place> findDuplicateCandidates(@Param("normalizedName") String normalizedName,
            @Param("normalizedAddress") String normalizedAddress);

    @Query(value = """
            SELECT p.* FROM places p
            WHERE ST_DWithin(
                p.location::geography,
                ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography,
                :radiusMeters
            )
            ORDER BY ST_Distance(
                p.location::geography,
                ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography
            )
            LIMIT 50
            """, nativeQuery = true)
    List<Place> findNearbyDuplicateCandidates(@Param("lat") double latitude, @Param("lng") double longitude,
            @Param("radiusMeters") double radiusMeters);
}
