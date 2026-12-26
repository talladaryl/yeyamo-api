package com.yeyamo_mobile.api.feed_service.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Les candidats du Feed.
 *
 * <p>Les cinq lectures excluent les auteurs masques par un NOT EXISTS, et les
 * deux qui connaissent le porteur excluent en plus les publications qu'il a
 * ecartees. Dans la requete et non en memoire : une publication exclue ne doit
 * pas occuper une place dans la fenetre de candidats, sinon le porteur recoit
 * des pages plus courtes.</p>
 *
 * <p>Le masquage porte sur l'<strong>auteur</strong> et non sur la publication,
 * parce qu'un jeton d'acces reste valide jusqu'a trente minutes apres la
 * desactivation : une publication projetee apres l'evenement doit disparaitre
 * elle aussi.</p>
 */
public interface SpringFeedPostRepository extends JpaRepository<FeedPostEntity, UUID> {

    @Query("""
            select p from FeedPostEntity p
            where p.available = true
              and not exists (
                select 1 from DeactivatedAuthorEntity d
                where d.authorId = p.authorId and d.masked = true)
            order by p.publishedAt desc
            """)
    List<FeedPostEntity> findAvailableCandidates(Pageable pageable);

    /**
     * Les publications dont la REFERENCE est incomplete (3b.1 a).
     *
     * <p>Une publication qui porte un {@code reference_type} mais dont le
     * sous-type ou l'etat est NUL : les migrations V13 et V14 ont ajoute ces
     * colonnes sans remplir les lignes existantes, et le consommateur ne les
     * remplit qu'a l'arrivee d'un nouvel evenement.</p>
     *
     * <p>Triee par identifiant pour que la pagination soit stable : sans ordre
     * total, deux pages pourraient rendre la meme ligne et en sauter une autre.</p>
     */
    @Query("""
            select p from FeedPostEntity p
            where p.referenceType is not null
              and p.referenceType <> 'NONE'
              and (p.referenceSubtype is null or p.referenceState is null)
            order by p.postId
            """)
    List<FeedPostEntity> findWithIncompleteReference(Pageable pageable);

    @Query("""
            select p from FeedPostEntity p
            where p.available = true and p.authorId = :authorId
              and not exists (
                select 1 from DeactivatedAuthorEntity d
                where d.authorId = p.authorId and d.masked = true)
            order by p.publishedAt desc
            """)
    List<FeedPostEntity> findAvailableByAuthor(@Param("authorId") String authorId, Pageable pageable);

    @Query("""
            select p from FeedPostEntity p
            where p.available = true and p.authorId in :authorIds
              and not exists (
                select 1 from DeactivatedAuthorEntity d
                where d.authorId = p.authorId and d.masked = true)
            order by p.publishedAt desc
            """)
    List<FeedPostEntity> findAvailableByAuthors(@Param("authorIds") Collection<String> authorIds, Pageable pageable);

    /** Les candidats de l'audience « Pour toi », pour ce porteur. */
    @Query("""
            select p from FeedPostEntity p
            where p.available = true
              and not exists (
                select 1 from DeactivatedAuthorEntity d
                where d.authorId = p.authorId and d.masked = true)
              and not exists (
                select 1 from PostFeedbackEntity f
                where f.postId = p.postId
                  and f.viewerId = :viewerId
                  and f.signal = com.yeyamo_mobile.api.feed_service.domain.model.PostFeedbackSignal.NOT_INTERESTED)
            order by p.publishedAt desc
            """)
    List<FeedPostEntity> candidatesForViewer(@Param("viewerId") String viewerId, Pageable pageable);

    /** Meme exclusion, pour l'audience « Abonnements ». */
    @Query("""
            select p from FeedPostEntity p
            where p.available = true
              and p.authorId in :authorIds
              and not exists (
                select 1 from DeactivatedAuthorEntity d
                where d.authorId = p.authorId and d.masked = true)
              and not exists (
                select 1 from PostFeedbackEntity f
                where f.postId = p.postId
                  and f.viewerId = :viewerId
                  and f.signal = com.yeyamo_mobile.api.feed_service.domain.model.PostFeedbackSignal.NOT_INTERESTED)
            order by p.publishedAt desc
            """)
    List<FeedPostEntity> candidatesByAuthorsForViewer(@Param("authorIds") Collection<String> authorIds,
            @Param("viewerId") String viewerId, Pageable pageable);
}
