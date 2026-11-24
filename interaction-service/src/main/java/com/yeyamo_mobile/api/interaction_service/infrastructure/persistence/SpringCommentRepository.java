package com.yeyamo_mobile.api.interaction_service.infrastructure.persistence;
import java.util.*;import org.springframework.data.domain.Pageable;import org.springframework.data.jpa.repository.JpaRepository;import org.springframework.data.jpa.repository.Modifying;import org.springframework.data.jpa.repository.Query;import org.springframework.data.repository.query.Param;import com.yeyamo_mobile.api.interaction_service.domain.model.CommentStatus;

/**
 * Les commentaires d'une publication.
 *
 * <p>La liste et le compte excluent les auteurs masques par un NOT EXISTS :
 * pendant le delai de grace, un commentaire ecrit par un compte en attente de
 * suppression est invisible, y compris s'il a ete ecrit <em>apres</em>
 * l'evenement de desactivation -- c'est le masquage par auteur et non par
 * commentaire qui le garantit.</p>
 *
 * <p>A l'effacement, le masquage est leve : les commentaires sont conserves et
 * reapparaissent signes « Compte supprime ». Voir la migration V9.</p>
 */
public interface SpringCommentRepository extends JpaRepository<CommentEntity,UUID>,org.springframework.data.jpa.repository.JpaSpecificationExecutor<CommentEntity>{

 @Query("""
         select c from CommentEntity c
         where c.postId = :postId and c.status = :status
           and not exists (
             select 1 from DeactivatedAuthorEntity d
             where d.authorId = c.authorId and d.masked = true)
         order by c.createdAt asc
         """)
 List<CommentEntity>findByPostIdAndStatusOrderByCreatedAtAsc(@Param("postId")UUID postId,@Param("status")CommentStatus status,Pageable page);

 @Query("""
         select count(c) from CommentEntity c
         where c.postId = :postId and c.status = :status
           and not exists (
             select 1 from DeactivatedAuthorEntity d
             where d.authorId = c.authorId and d.masked = true)
         """)
 long countByPostIdAndStatus(@Param("postId")UUID postId,@Param("status")CommentStatus status);

 /** Les publications sur lesquelles cet auteur a commente : sert a vider leur cache. */
 @Query("select distinct c.postId from CommentEntity c where c.authorId = :authorId")
 List<UUID> findPostIdsCommentedBy(@Param("authorId")String authorId);

 /** Les « j'aime » que cet auteur a mis sur des commentaires. */
 @Modifying
 @Query("delete from CommentLikeEntity l where l.userId = :authorId")
 int deleteCommentLikesOf(@Param("authorId")String authorId);
}
