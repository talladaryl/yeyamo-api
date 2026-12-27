package com.yeyamo_mobile.api.user_service.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface SpringDataBlockRepository extends JpaRepository<BlockEntity, BlockEntity.BlockId> {
    
    boolean existsByIdBlockerIdAndIdBlockedId(UUID blockerId, UUID blockedId);

    @Query("SELECT b.id.blockedId FROM BlockEntity b WHERE b.id.blockerId = :userId")
    List<UUID> findBlockedIds(UUID userId);

    @Query("SELECT b.id.blockerId FROM BlockEntity b WHERE b.id.blockedId = :userId")
    List<UUID> findBlockerIds(UUID userId);

    // Vérifier si l'un des deux a bloqué l'autre (dans les deux sens)
    @Query("""
        SELECT CASE WHEN COUNT(b) > 0 THEN true ELSE false END 
        FROM BlockEntity b 
        WHERE (b.id.blockerId = :userId1 AND b.id.blockedId = :userId2)
        OR (b.id.blockerId = :userId2 AND b.id.blockedId = :userId1)
        """)
    boolean existsBlockInEitherDirection(UUID userId1, UUID userId2);

    /**
     * Tous les blocages, traduits en identifiants d'AUTHENTIFICATION (AP 1.4).
     *
     * <p><strong>Pourquoi une jointure et non deux requetes.</strong>
     * {@code blocks} est clef sur {@code user_profiles.id}, tandis que
     * {@code feed_blocked_authors} de feed-service est clef sur l'identifiant
     * d'authentification. Relire les profils en second appel ferait, pour chaque
     * page, autant de lectures que de lignes ; la jointure les rend deja
     * traduits.</p>
     *
     * <p>Un blocage dont l'un des deux profils n'a pas d'identifiant
     * d'authentification est ECARTE par la jointure : il ne designe rien que
     * feed-service puisse masquer.</p>
     *
     * <p>Trie par les deux identifiants pour que la pagination soit stable, et
     * curseur sur le couple : {@code blocks} n'a pas de clef technique a parcourir.</p>
     */
    @Query("""
            select blocker.authUserId, blocked.authUserId, b.createdAt
              from BlockEntity b
              join UserProfileEntity blocker on blocker.id = b.id.blockerId
              join UserProfileEntity blocked on blocked.id = b.id.blockedId
             where blocker.authUserId is not null and blocked.authUserId is not null
               and (:afterBlocker is null
                    or blocker.authUserId > :afterBlocker
                    or (blocker.authUserId = :afterBlocker and blocked.authUserId > :afterBlocked))
             order by blocker.authUserId, blocked.authUserId
            """)
    List<Object[]> findBlockPairsAfter(@org.springframework.data.repository.query.Param("afterBlocker") String afterBlocker,
            @org.springframework.data.repository.query.Param("afterBlocked") String afterBlocked,
            org.springframework.data.domain.Pageable pageable);

    /** Coupe les blocages d'un profil, dans les deux sens. */
    @Modifying
    @Query("DELETE FROM BlockEntity b WHERE b.id.blockerId = :profileId OR b.id.blockedId = :profileId")
    int deleteAllInvolving(UUID profileId);
}
