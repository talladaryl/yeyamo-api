package com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence;import java.time.Instant;import java.util.*;import org.springframework.data.domain.Pageable;import org.springframework.data.jpa.repository.*;import org.springframework.data.repository.query.Param;
public interface CandidateRepository extends JpaRepository<CandidateEntity,String>{@Modifying@Query("update CandidateEntity c set c.popularity=case when c.popularity+:delta<0 then 0 else c.popularity+:delta end,c.updatedAt=:now where c.sourceId=:id")int adjust(@Param("id")String id,@Param("delta")double delta,@Param("now")Instant now);List<CandidateEntity>findByActiveTrueOrderByPopularityDescPublishedAtDesc(Pageable page);List<CandidateEntity>findByTargetId(String targetId);

    /**
     * Les candidats de type LIEU encore prives d'identifiant de fiche (F5 a).
     *
     * <p>{@code V10} ajoute la colonne, mais un {@code ADD COLUMN} laisse les
     * lignes existantes a NUL -- c'est son contrat. Et aucune synchronisation ne
     * viendra les remplir : catalog-service ne republiera pas ses actifs. Sans
     * rattrapage, les propositions de lieu deja projetees resteraient non
     * touchables.</p>
     *
     * <p>Trie par identifiant de source pour que la pagination soit stable.</p>
     */
    @Query("""
            select c from CandidateEntity c
            where c.externalId is null
              and c.kind = com.yeyamo_mobile.api.recommendation_service.domain.CandidateKind.PLACE
              and c.sourceId like 'catalog:%'
            order by c.sourceId
            """)
    List<CandidateEntity> findPlaceCandidatesWithoutExternalId(Pageable pageable);
@Query(value="select c.category_code,sum(s.weight) from recommendation_user_signals s join recommendation_candidates c on c.source_id=s.source_id where s.user_id=:user and c.category_code is not null and s.weight>0 group by c.category_code",nativeQuery=true)List<Object[]>affinities(@Param("user")String user);}
