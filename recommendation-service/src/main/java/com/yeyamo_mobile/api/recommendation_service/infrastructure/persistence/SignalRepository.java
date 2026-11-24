package com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence;import java.util.*;import org.springframework.data.jpa.repository.JpaRepository;public interface SignalRepository extends JpaRepository<SignalEntity,SignalId>{List<SignalEntity>findByIdUserId(String userId);
    /**
     * Les signaux de recommandation de cette personne.
     *
     * <p>{@code e.id.userId} et non {@code e.userId} : SignalEntity porte un
     * {@code @EmbeddedId SignalId}, qui regroupe le porteur et la source.</p>
     */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from SignalEntity e where e.id.userId = :userId")
    int deleteByUserId(@org.springframework.data.repository.query.Param("userId") String userId);
}
