package com.yeyamo_mobile.api.payment_service.infrastructure.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface PaymentAttemptRepository extends JpaRepository<PaymentAttemptEntity, UUID> {
    Optional<PaymentAttemptEntity> findByReference(String reference);
    Optional<PaymentAttemptEntity> findByIdempotencyKey(String idempotencyKey);
    Optional<PaymentAttemptEntity> findBySourceServiceAndSourceId(String sourceService, UUID sourceId);

    /**
     * Les paiements en attente depuis plus que le seuil, par lots.
     *
     * <p>Seuls {@code INITIATED} : {@code HOLD} n'est pas inclus, parce qu'un
     * blocage de conformite peut durer des jours et qu'il ne doit
     * <strong>jamais</strong> expirer. Les etats terminaux n'ont plus rien a
     * relire.</p>
     *
     * <p><strong>Verrou maison</strong> : {@code PESSIMISTIC_WRITE} avec
     * {@code jakarta.persistence.lock.timeout = -2}, ce qui donne
     * {@code FOR UPDATE SKIP LOCKED} sur PostgreSQL. Deux instances du service
     * peuvent donc balayer en parallele sans se marcher dessus ni s'attendre :
     * chacune prend les lignes que l'autre n'a pas.</p>
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("select a from PaymentAttemptEntity a "
            + "where a.status = com.yeyamo_mobile.api.payment_service.domain.PaymentAttemptStatus.INITIATED "
            + "and a.createdAt <= :threshold order by a.createdAt asc")
    List<PaymentAttemptEntity> findPendingOlderThan(@Param("threshold") Instant threshold, Limit limit);

    /** Variante pratique : le lot exprime en nombre de lignes. */
    default List<PaymentAttemptEntity> findPendingOlderThan(Instant threshold, int batchSize) {
        return findPendingOlderThan(threshold, Limit.of(batchSize));
    }
}
