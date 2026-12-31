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
/**
  * Les publications de l'auteur pour lui-meme, epinglees d'abord (C6c P3).
  *
  * <p>L'ordre a trois niveaux : les epinglees avant les autres, puis de la plus
  * recemment epinglee a la plus ancienne, puis l'ordre d'avant -- la derniere
  * touchee en premier. Le {@code case when} porte sur une COLONNE et non sur un
  * parametre : c'est la forme que PostgreSQL type sans difficulte, contrairement
  * a un parametre nul sans type.</p>
  */
 @Query("""
         select p from PostEntity p
         where p.authorId = :authorId and p.status <> :excluded
         order by case when p.pinnedAt is null then 1 else 0 end, p.pinnedAt desc, p.updatedAt desc
         """)
 List<PostEntity> findByAuthorPinnedFirst(@Param("authorId")String authorId,@Param("excluded")PostStatus excluded,Pageable page);

 /** Le nombre d'epingles deja posees par cet auteur : la limite est de trois. */
 /**
  * Les identifiants des publications PUBLIEES d'un auteur (P4).
  *
  * <p>Une projection d'identifiants, pas des entites : le total des j'aime recus
  * se compte chez interaction-service, qui n'a besoin que de ces identifiants-la.
  * Charger les publications entieres pour n'en lire que l'identifiant toucherait
  * leurs collections LAZY, et c'est exactement le defaut du 27/12.</p>
  *
  * <p>La visibilite n'est PAS filtree : un j'aime recu sur une publication privee
  * reste un j'aime recu. Seul le statut compte -- un brouillon n'a jamais ete vu
  * de personne.</p>
  */
 @Query("""
         select p.id from PostEntity p
         where p.authorId = :authorId and p.status = :status
         order by p.id
         """)
 List<UUID> findPublishedIdsByAuthor(@Param("authorId")String authorId,@Param("status")PostStatus status);

 long countByAuthorIdAndPinnedAtIsNotNull(String authorId);

 /**
  * Le nombre de publications PUBLIEES et PUBLIQUES de cet auteur (G3 R55).
  *
  * <p>Un COMPTAGE, et non la taille d'une liste : `posts_count` du profil public
  * valait `publicPosts.data?.length` -- la longueur de la page deja chargee,
  * plafonnee a 50 par la route. Un compte de deux cents publications affichait
  * donc « 50 ». C'est le meme defaut que P4 avait constate sur son propre
  * profil, dans l'autre ecran.</p>
  *
  * <p>Les memes trois criteres que `findByAuthorIdAndStatusAndVisibility...` :
  * un brouillon ou une publication privee ne compte pas.</p>
  */
 long countByAuthorIdAndStatusAndVisibility(String authorId, PostStatus status, PostVisibility visibility);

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
         order by case when p.pinnedAt is null then 1 else 0 end, p.pinnedAt desc, p.publishedAt desc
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
