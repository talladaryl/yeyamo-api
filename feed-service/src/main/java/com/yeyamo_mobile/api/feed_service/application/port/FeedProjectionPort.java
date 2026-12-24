package com.yeyamo_mobile.api.feed_service.application.port;import java.time.Instant;import java.util.*;import com.yeyamo_mobile.api.feed_service.domain.model.*;
public interface FeedProjectionPort{void savePost(FeedPost p);Optional<FeedPost>findPost(UUID id);FeedMetric metric(UUID id);void saveMetric(FeedMetric m);void adjustSignal(String user,UUID post,double weight);List<FeedCandidate>candidates(int limit);default List<FeedCandidate>candidatesByAuthor(String authorId,int limit){return List.of();}default List<FeedCandidate> candidatesByAuthors(Set<String> authorIds,int limit){return List.of();}
 /**
  * Les memes candidats, sans les publications que ce porteur a ecartees.
  *
  * <p>Les deux variantes par defaut retombent sur les versions sans porteur :
  * les doubles de test qui ne connaissent pas les avis gardent leur
  * comportement.</p>
  */
 default List<FeedCandidate> candidatesForViewer(String viewerId,int limit){return candidates(limit);}
 default List<FeedCandidate> candidatesByAuthorsForViewer(Set<String> authorIds,String viewerId,int limit){return candidatesByAuthors(authorIds,limit);}
 /** Enregistre l'avis du porteur ; le dernier gagne. */
 default void recordFeedback(String viewerId,UUID postId,PostFeedbackSignal signal){}
 /**
  * Le cycle de vie d'un auteur : masque, efface, et date du dernier evenement.
  *
  * <p>Methodes par defaut inoffensives : les doubles de test qui ne connaissent
  * pas la suppression de compte gardent leur comportement.</p>
  */
 default AuthorLifecycleState authorLifecycle(String authorId){return AuthorLifecycleState.UNKNOWN;}
 default void saveAuthorLifecycle(String authorId,boolean masked,boolean erased,Instant lastEventAt){}
 /** Les signaux d'affinite de ce spectateur, supprimes a l'effacement. */
 default int deleteViewerSignals(String viewerId){return 0;}
 /** Les avis de ce spectateur sur des publications, supprimes a l'effacement. */
 default int deleteViewerFeedback(String viewerId){return 0;}
 Map<String,Double>authorAffinities(String user);default void saveCultureContent(CultureContentLink content){}default Optional<CultureContentLink> findCultureContent(UUID contentId){return Optional.empty();}default void muteAuthor(String viewerId,String authorId){}default void unmuteAuthor(String viewerId,String authorId){}default Set<String> mutedAuthors(String viewerId){return Set.of();}
 /**
  * Les blocages connus localement (H1.2).
  *
  * <p>Dernier echelon de repli du fil : quand la route interne de user-service
  * ne repond plus et que le cache est vide, le fil ferme au moins ces
  * comptes-la plutot que de rendre 503 et de ne rien afficher du tout.</p>
  *
  * <p>Methodes par defaut inoffensives : les doubles de test qui ne connaissent
  * pas les blocages gardent leur comportement.</p>
  */
 default void blockAuthor(String blockerId,String blockedId){}
 default void unblockAuthor(String blockerId,String blockedId){}
 /** Les deux sens du blocage, reunis pour ce spectateur. */
 default Set<String> locallyBlockedAuthors(String viewerId){return Set.of();}}
