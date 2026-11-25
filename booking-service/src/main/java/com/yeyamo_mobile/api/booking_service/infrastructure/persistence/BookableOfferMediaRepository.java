package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookableOfferMediaRepository
        extends JpaRepository<BookableOfferMediaEntity, BookableOfferMediaEntity.Key> {

    List<BookableOfferMediaEntity> findByOfferIdOrderByPositionAsc(UUID offerId);

    long countByOfferId(UUID offerId);

    @Modifying
    @Query("delete from BookableOfferMediaEntity m where m.offerId = :offerId")
    void deleteByOfferId(@Param("offerId") UUID offerId);
}
