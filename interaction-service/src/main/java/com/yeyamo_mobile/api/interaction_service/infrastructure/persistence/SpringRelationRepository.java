package com.yeyamo_mobile.api.interaction_service.infrastructure.persistence;
import java.util.*;import org.springframework.data.domain.Pageable;import org.springframework.data.jpa.repository.JpaRepository;import com.yeyamo_mobile.api.interaction_service.domain.model.RelationType;
public interface SpringRelationRepository extends JpaRepository<RelationEntity,UUID>{
 Optional<RelationEntity> findByPostIdAndUserIdAndType(UUID postId,String userId,RelationType type);long countByPostIdAndType(UUID postId,RelationType type);
 List<RelationEntity> findByUserIdAndTypeOrderByCreatedAtDesc(String userId,RelationType type,Pageable page);
 /**
  * Tous les « j'aime » et favoris de cette personne.
  *
  * <p>Lus avant d'etre supprimes : chaque ligne doit produire un
  * {@code interaction.like.removed} ou {@code interaction.favorite.removed},
  * que feed-service consomme pour decrementer sa copie des compteurs.</p>
  */
 List<RelationEntity> findByUserId(String userId);
 /**
  * Le nombre de « j'aime » posés sur un LOT de publications (P4).
  *
  * <p>UNE requete agregee, et non un compte par publication : le total des j'aime
  * recus d'un compte en demanderait autant que de publications. L'index
  * {@code idx_relation_post_type(post_id,type)} de la migration V1 la sert
  * directement.</p>
  *
  * <p>Les j'aime qu'une personne se serait poses a elle-meme comptent comme les
  * autres : la regle produit est « les j'aime recus », et l'application interdit
  * deja de s'aimer soi-meme en amont.</p>
  */
 @org.springframework.data.jpa.repository.Query("""
         select count(r) from RelationEntity r
         where r.type = :type and r.postId in :postIds
         """)
 long countByTypeAndPostIdIn(@org.springframework.data.repository.query.Param("type")RelationType type,
         @org.springframework.data.repository.query.Param("postIds")Collection<UUID> postIds);

}
