package com.yeyamo_mobile.api.interaction_service.domain.port;
import java.util.*;import com.yeyamo_mobile.api.interaction_service.domain.model.*;
public interface RelationRepository{
 Optional<PostRelation> find(UUID postId,String userId,RelationType type);PostRelation save(PostRelation relation);void delete(PostRelation relation);
 long count(UUID postId,RelationType type);
 /** Le nombre de relations de ce type sur un LOT de publications (P4) : une seule requete. */
 long countOnPosts(Collection<UUID> postIds,RelationType type);List<PostRelation> findFavorites(String userId,int limit);List<PostRelation> findLikes(String userId,int limit);
}
