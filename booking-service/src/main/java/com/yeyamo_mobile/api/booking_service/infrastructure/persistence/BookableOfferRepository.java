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
    @Query("select o from BookableOfferEntity o where o.status = :status "
            + "and (:kind is null or o.kind = :kind) "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where p.ownerUserId = o.ownerUserId and p.status <> 'APPROVED') "
            + "and exists (select 1 from ActivitySlotEntity s where s.offerId = o.id "
            + "  and s.startsAt > :after and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN "
            + "  and s.reservedCount < s.capacity) "
            + "order by o.publishedAt desc")
    Page<BookableOfferEntity> findPublishedWithOpenSlots(@Param("status") OfferStatus status,
            @Param("kind") OfferKind kind, @Param("after") Instant after, Pageable pageable);

    @Query("select o from BookableOfferEntity o where o.id = :id and o.status = :status "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where p.ownerUserId = o.ownerUserId and p.status <> 'APPROVED')")
    Optional<BookableOfferEntity> findVisibleById(@Param("id") UUID id, @Param("status") OfferStatus status);
}
