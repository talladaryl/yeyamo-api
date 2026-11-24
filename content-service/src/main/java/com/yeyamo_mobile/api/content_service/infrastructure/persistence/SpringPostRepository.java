package com.yeyamo_mobile.api.content_service.infrastructure.persistence;
import java.util.*;import org.springframework.data.domain.Pageable;import org.springframework.data.jpa.repository.*;import org.springframework.data.repository.query.Param;
import com.yeyamo_mobile.api.content_service.domain.model.*;

/**
 * Les lectures publiques excluent les auteurs desactives par un NOT EXISTS.
 *
 * <p>Dans la requete, et non par un filtre en memoire : une publication masquee
 * ne doit pas occuper une place dans la fenetre de resultats, sinon les listes
 * raccourcissent. Les lectures privees — {@code findByAuthorId...} pour
 * {@code /posts/me} — ne filtrent rien : son auteur doit continuer de voir ses
 * propres publications pendant le delai de grace, c'est ce qui rend la
 * reactivation comprehensible.</p>
 */
public interface SpringPostRepository extends JpaRepository<PostEntity,UUID>{
 List<PostEntity> findByAuthorIdAndStatusNotOrderByUpdatedAtDesc(String authorId,PostStatus status,Pageable page);

 /** Toutes les publications d'un auteur, quel que soit leur statut : sert a l'effacement. */
 List<PostEntity> findByAuthorId(String authorId);

 @Query("""
         select p from PostEntity p
         where p.id in :ids and p.status = :status and p.visibility = :visibility
           and not exists (select 1 from DeactivatedAuthorEntity d where d.authorId = p.authorId and d.masked = true)
         """)
 List<PostEntity> findByIdInAndStatusAndVisibility(@Param("ids")List<UUID> ids,@Param("status")PostStatus status,@Param("visibility")PostVisibility visibility);

 @Query("""
         select p from PostEntity p
         where p.authorId = :authorId and p.status = :status and p.visibility = :visibility
           and not exists (select 1 from DeactivatedAuthorEntity d where d.authorId = p.authorId and d.masked = true)
         order by p.publishedAt desc
         """)
 List<PostEntity> findByAuthorIdAndStatusAndVisibilityOrderByPublishedAtDesc(@Param("authorId")String authorId,@Param("status")PostStatus status,@Param("visibility")PostVisibility visibility,Pageable page);

 @Query("""
         select distinct p from PostEntity p join p.hashtags h
         where h = :tag and p.status = :status and p.visibility = :visibility
           and not exists (select 1 from DeactivatedAuthorEntity d where d.authorId = p.authorId and d.masked = true)
         order by p.publishedAt desc
         """)
 List<PostEntity> byHashtag(@Param("tag")String tag,@Param("status")PostStatus status,@Param("visibility")PostVisibility visibility,Pageable page);

 @Query("""
         select p from PostEntity p
         where p.catalogAssetId = :assetId and p.status = :status and p.visibility = :visibility
           and not exists (select 1 from DeactivatedAuthorEntity d where d.authorId = p.authorId and d.masked = true)
         order by p.publishedAt desc
         """)
 List<PostEntity> findByCatalogAssetIdAndStatusAndVisibilityOrderByPublishedAtDesc(@Param("assetId")UUID assetId,@Param("status")PostStatus status,@Param("visibility")PostVisibility visibility,Pageable page);
}
