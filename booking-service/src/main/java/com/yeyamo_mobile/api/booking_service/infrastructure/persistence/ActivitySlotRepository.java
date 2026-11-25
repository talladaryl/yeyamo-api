package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;

import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface ActivitySlotRepository extends JpaRepository<ActivitySlotEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ActivitySlotEntity s where s.id=:id")
    Optional<ActivitySlotEntity> findLocked(@Param("id") UUID id);

    List<ActivitySlotEntity> findByActivityIdAndStartsAtAfterOrderByStartsAtAsc(String activity, Instant after);

    @Query("select s from ActivitySlotEntity s where s.activityId = :activity and s.startsAt > :after "
            + "and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN "
            + "and s.reservedCount < s.capacity order by s.startsAt asc")
    List<ActivitySlotEntity> findBookableByActivityId(@Param("activity") String activity, @Param("after") Instant after);

    Page<ActivitySlotEntity> findByPlaceIdAndStartsAtAfterOrderByStartsAtAsc(UUID placeId, Instant after, Pageable pageable);

    Page<ActivitySlotEntity> findByPlaceIdOrderByStartsAtAsc(UUID placeId, Pageable pageable);

    Page<ActivitySlotEntity> findByStartsAtAfterOrderByStartsAtAsc(Instant after, Pageable pageable);

    @Query("select s from ActivitySlotEntity s where s.startsAt > :after "
            + "and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN "
            + "and s.reservedCount < s.capacity order by s.startsAt asc")
    Page<ActivitySlotEntity> findBookableAfter(@Param("after") Instant after, Pageable pageable);

    @Query("select s from ActivitySlotEntity s where s.placeId = :placeId and s.startsAt > :after "
            + "and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN "
            + "and s.reservedCount < s.capacity order by s.startsAt asc")
    Page<ActivitySlotEntity> findBookableByPlaceIdAfter(@Param("placeId") UUID placeId, @Param("after") Instant after,
            Pageable pageable);

    /**
     * Les creneaux reservables d'une activite, hors partenaires non approuves.
     *
     * <p>Le rattachement passe par {@code ownerUserId} : c'est la colonne que porte un
     * creneau. L'exclusion est faite dans la requete, pas apres coup.</p>
     */
    @Query("select s from ActivitySlotEntity s where s.activityId = :activity and s.startsAt > :after "
            + "and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN "
            + "and s.reservedCount < s.capacity "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where p.ownerUserId = s.ownerUserId and p.status <> 'APPROVED') order by s.startsAt asc")
    List<ActivitySlotEntity> findVisibleByActivityId(@Param("activity") String activity, @Param("after") Instant after);

    @Query("select s from ActivitySlotEntity s where s.startsAt > :after "
            + "and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN "
            + "and s.reservedCount < s.capacity "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where p.ownerUserId = s.ownerUserId and p.status <> 'APPROVED') order by s.startsAt asc")
    Page<ActivitySlotEntity> findVisibleAfter(@Param("after") Instant after, Pageable pageable);

    @Query("select s from ActivitySlotEntity s where s.placeId = :placeId and s.startsAt > :after "
            + "and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN "
            + "and s.reservedCount < s.capacity "
            + "and not exists (select 1 from PartnerStatusProjection p "
            + "  where p.ownerUserId = s.ownerUserId and p.status <> 'APPROVED') order by s.startsAt asc")
    Page<ActivitySlotEntity> findVisibleByPlaceIdAfter(@Param("placeId") UUID placeId, @Param("after") Instant after,
            Pageable pageable);

    // --------------------------------------------------------- P5 : les offres

    /** Tous les creneaux d'une offre sur une periode, ouverts ou fermes. */
    @Query("select s from ActivitySlotEntity s where s.offerId = :offerId "
            + "and s.startsAt >= :from and s.startsAt < :until order by s.startsAt asc")
    List<ActivitySlotEntity> findByOfferAndPeriod(@Param("offerId") UUID offerId, @Param("from") Instant from,
            @Param("until") Instant until);

    /** Les creneaux reservables d'une offre : ouverts, futurs, et pas complets. */
    @Query("select s from ActivitySlotEntity s where s.offerId = :offerId and s.startsAt > :after "
            + "and s.startsAt < :until "
            + "and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN "
            + "and s.reservedCount < s.capacity order by s.startsAt asc")
    List<ActivitySlotEntity> findBookableByOffer(@Param("offerId") UUID offerId, @Param("after") Instant after,
            @Param("until") Instant until);

    /** Le prochain creneau ouvert d'une offre, pour la carte de la liste du partenaire. */
    @Query("select min(s.startsAt) from ActivitySlotEntity s where s.offerId = :offerId "
            + "and s.startsAt > :after "
            + "and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN")
    Instant findNextOpenStart(@Param("offerId") UUID offerId, @Param("after") Instant after);

    /** Vrai si l'offre a au moins un creneau futur et ouvert : condition de publication. */
    @Query("select count(s) from ActivitySlotEntity s where s.offerId = :offerId and s.startsAt > :after "
            + "and s.status = com.yeyamo_mobile.api.booking_service.domain.SlotStatus.OPEN")
    long countFutureOpen(@Param("offerId") UUID offerId, @Param("after") Instant after);

    /** Les debuts deja pris par l'offre, pour ignorer un doublon de repetition. */
    @Query("select s.startsAt from ActivitySlotEntity s where s.offerId = :offerId and s.startsAt in :starts")
    List<Instant> findExistingStarts(@Param("offerId") UUID offerId, @Param("starts") List<Instant> starts);

    long countByOfferId(UUID offerId);
}
