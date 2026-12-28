package com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AdventurePlanRepository extends JpaRepository<AdventurePlanEntity, UUID> {
    Page<AdventurePlanEntity> findByUserIdOrderByCreatedAtDesc(String userId, Pageable pageable);

    @EntityGraph(attributePaths = { "days", "days.items" })
    @Query("select p from AdventurePlanEntity p where p.id = :id and p.userId = :userId")
    Optional<AdventurePlanEntity> findDetailByIdAndUserId(@Param("id") UUID id, @Param("userId") String userId);

    /**
     * Le planning deja enregistre sous cette cle de tentative (AP 2.1 c).
     *
     * <p>La cle est portee par le COMPTE : deux personnes peuvent envoyer la meme
     * chaine sans se gener, et c'est ce que l'index unique
     * {@code (user_id, idempotency_key)} exprime.</p>
     */
    @Query("select p from AdventurePlanEntity p where p.userId = :userId and p.idempotencyKey = :key")
    Optional<AdventurePlanEntity> findByUserIdAndIdempotencyKey(@Param("userId") String userId,
            @Param("key") String key);

    /*
     * AP 2.1 b, decision du 27/12 : il n'y a volontairement AUCUNE lecture
     * « a qui appartient ce planning ». Une telle methode a existe ici pour
     * distinguer un planning absent d'un planning d'autrui ; elle a ete retiree
     * parce que cette distinction est un oracle d'existence. Un planning qu'on ne
     * possede pas est introuvable, point. Ne pas la reintroduire.
     */

    /** Les plans d'aventure de cette personne. Leurs jours et elements partent par la cascade de la cle etrangere. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from AdventurePlanEntity e where e.userId = :userId")
    int deleteByUserId(@org.springframework.data.repository.query.Param("userId") String userId);
}
