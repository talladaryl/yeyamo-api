package com.yeyamo_mobile.api.auth_service.repository;


import java.time.Instant;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import com.yeyamo_mobile.api.auth_service.models.User;

public interface UserRepository extends JpaRepository<User,Long>, JpaSpecificationExecutor<User> {

    Optional<User> findByEmail(String email);

    Optional<User> findByPhone(String phone);

    boolean existsByEmail(String email);

    boolean existsByPhone(String phone);

    /**
     * Les comptes dont l'effacement est du, verrouilles et sans attente.
     *
     * <p>{@code PESSIMISTIC_WRITE} pose le {@code FOR UPDATE}, et le repere
     * {@code jakarta.persistence.lock.timeout = -2} y ajoute
     * {@code SKIP LOCKED} : deux instances d'auth-service qui tournent en meme
     * temps se partagent les lots au lieu de s'attendre, et aucun compte n'est
     * traite deux fois. C'est le meme motif de verrouillage que les publicateurs
     * d'outbox du depot, avec l'abandon immediat en plus.</p>
     *
     * <p>Seuls les identifiants sont rendus : l'effacement de chaque compte a
     * lieu dans sa propre transaction, pour qu'un echec n'emporte pas le lot.</p>
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select u.id from User u
            where u.status = com.yeyamo_mobile.api.auth_service.enums.UserStatus.PENDING_DELETION
              and u.deletionScheduledAt is not null
              and u.deletionScheduledAt <= :now
            order by u.deletionScheduledAt asc
            """)
    List<Long> findDueForDeletion(@Param("now") Instant now, Pageable pageable);
}
