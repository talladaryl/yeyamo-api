package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.domain.OfferStatus;

import jakarta.persistence.LockModeType;

public interface BookableOfferRepository extends JpaRepository<BookableOfferEntity, UUID> {

    /**
     * Le titre, le lieu et la couverture de plusieurs offres, en UNE requete (F3.1).
     *
     * <p><strong>Pourquoi du SQL natif.</strong> La couverture est « le media de plus
     * petite position pour cette offre ». JPQL ne sait pas exprimer un {@code LIMIT}
     * dans une sous-requete de facon portable ; {@code LEFT JOIN LATERAL} le dit en
     * une ligne, et ce depot emploie deja du SQL natif ailleurs.</p>
     *
     * <p><strong>Pourquoi une seule requete.</strong> Lire l'offre par reservation
     * donnerait une requete par ligne de « Mes reservations » -- exactement le defaut
     * de latence que F0.2 a corrige sur la creation d'un lieu. Une liste de vingt
     * reservations ne doit couter qu'une requete de plus.</p>
     *
     * <p>Une liste vide ne doit PAS atteindre cette requete : {@code IN ()} est
     * invalide en SQL. L'appelant s'en garde.</p>
     */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT o.id AS offer_id,
                   o.title AS title,
                   o.location_name AS location_name,
                   m.media_id AS cover_media_id
            FROM bookable_offers o
            LEFT JOIN LATERAL (
                SELECT om.media_id
                FROM bookable_offer_media om
                WHERE om.offer_id = o.id
                ORDER BY om.position ASC
                LIMIT 1
            ) m ON TRUE
            WHERE o.id IN (:ids)
            """, nativeQuery = true)
    java.util.List<Object[]> findCardFieldsByIds(
            @org.springframework.data.repository.query.Param("ids") java.util.Collection<java.util.UUID> ids);


    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from BookableOfferEntity o where o.id = :id")
    Optional<BookableOfferEntity> findLocked(@Param("id") UUID id);

    List<BookableOfferEntity> findByOwnerUserIdOrderByCreatedAtDesc(String ownerUserId);

    /**
     * Les offres publiees d'un partenaire approuve.
     *
     * <p>L'exclusion des partenaires non approuves est faite <strong>dans la
     * requete</strong>, comme pour les creneaux : une offre suspendue ne doit pas
     * apparaitre, meme le temps d'un filtrage en memoire.</p>
     */
    /**
     * C7 1.3. Deux requetes au lieu d'un filtre conditionnel.
     *
     * <p>La requete portait {@code (:kind is null or o.kind = :kind)}. C'est le
     * motif qui fait repondre 500 a la liste d'administration des partenaires
     * (E1) : un enum nul arrive sans type a PostgreSQL, qui refuse alors la
     * requete entiere ({@code 42P18 could not determine data type of parameter}).
     * Le filtre {@code kind} de {@code GET /api/v1/offers} est facultatif, donc
     * ce chemin est atteignable.</p>
     *
     * <p>Les sous-requetes et le tri etant identiques dans les deux cas, la
     * correction est un dedoublement litteral plutot qu'une reecriture en API
     * Criteria : aucune condition ne change, et la variante sans filtre
     * n'envoie tout simplement plus le parametre.</p>
     */
    @Query("select o from BookableOfferEntity o where o.status = :status "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where p.ownerUserId = o.ownerUserId and p.status <> 'APPROVED') "
            + "and exists (select 1 from ActivitySlotEntity s where s.offerId = o.id "
            + "  and s.startsAt > :after and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN "
            + "  and s.reservedCount < s.capacity) "
            + "order by o.publishedAt desc")
    Page<BookableOfferEntity> findPublishedWithOpenSlots(@Param("status") OfferStatus status,
            @Param("after") Instant after, Pageable pageable);

    /** La meme liste, restreinte a un type d'offre. */
    @Query("select o from BookableOfferEntity o where o.status = :status "
            + "and o.kind = :kind "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where p.ownerUserId = o.ownerUserId and p.status <> 'APPROVED') "
            + "and exists (select 1 from ActivitySlotEntity s where s.offerId = o.id "
            + "  and s.startsAt > :after and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN "
            + "  and s.reservedCount < s.capacity) "
            + "order by o.publishedAt desc")
    Page<BookableOfferEntity> findPublishedWithOpenSlotsOfKind(@Param("status") OfferStatus status,
            @Param("kind") OfferKind kind, @Param("after") Instant after, Pageable pageable);

    /**
     * Les offres publiees RATTACHEES a un lieu (T2-B 3.1).
     *
     * <p>Memes conditions que la liste publique -- partenaire approuve, creneau
     * futur ouvert et non complet -- restreintes au lieu. La fiche d'un lieu
     * n'avait aucun moyen de montrer ses offres : {@code GET /offers} n'acceptait
     * que le type d'offre.</p>
     */
    @Query("select o from BookableOfferEntity o where o.status = :status "
            + "and o.placeId = :placeId "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where p.ownerUserId = o.ownerUserId and p.status <> 'APPROVED') "
            + "and exists (select 1 from ActivitySlotEntity s where s.offerId = o.id "
            + "  and s.startsAt > :after and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN "
            + "  and s.reservedCount < s.capacity) "
            + "order by o.publishedAt desc")
    Page<BookableOfferEntity> findPublishedWithOpenSlotsOfPlace(@Param("status") OfferStatus status,
            @Param("placeId") UUID placeId, @Param("after") Instant after, Pageable pageable);

    @Query("select o from BookableOfferEntity o where o.id = :id and o.status = :status "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where p.ownerUserId = o.ownerUserId and p.status <> 'APPROVED')")
    Optional<BookableOfferEntity> findVisibleById(@Param("id") UUID id, @Param("status") OfferStatus status);
}
