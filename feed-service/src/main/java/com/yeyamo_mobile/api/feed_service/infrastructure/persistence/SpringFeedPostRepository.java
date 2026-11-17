package com.yeyamo_mobile.api.feed_service.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SpringFeedPostRepository extends JpaRepository<FeedPostEntity, UUID> {
    List<FeedPostEntity> findByAvailableTrueOrderByPublishedAtDesc(Pageable p);

    List<FeedPostEntity> findByAuthorIdAndAvailableTrueOrderByPublishedAtDesc(String authorId, Pageable p);

    List<FeedPostEntity> findByAuthorIdInAndAvailableTrueOrderByPublishedAtDesc(Collection<String> authorIds,
            Pageable pageable);

    /**
     * Les candidats de l'audience « Pour toi », sans ce que le porteur a ecarte.
     *
     * <p>Le NOT EXISTS est dans la requete, et non un filtre en memoire : une
     * publication ecartee ne doit pas occuper une place dans la fenetre de
     * candidats, sinon le porteur recoit des pages plus courtes a mesure qu'il
     * ecarte des publications.</p>
     */
    @Query("""
            select p from FeedPostEntity p
            where p.available = true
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
                select 1 from PostFeedbackEntity f
                where f.postId = p.postId
                  and f.viewerId = :viewerId
                  and f.signal = com.yeyamo_mobile.api.feed_service.domain.model.PostFeedbackSignal.NOT_INTERESTED)
            order by p.publishedAt desc
            """)
    List<FeedPostEntity> candidatesByAuthorsForViewer(@Param("authorIds") Collection<String> authorIds,
            @Param("viewerId") String viewerId, Pageable pageable);
}
