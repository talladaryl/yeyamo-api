package com.yeyamo_mobile.api.content_service.domain.port;
import java.util.*;import com.yeyamo_mobile.api.content_service.domain.model.Post;
public interface PostRepository{
 Post save(Post post);Optional<Post> findById(UUID id);List<Post> findByAuthor(String authorId,int limit);
 /** Toutes les publications d'un auteur, sans limite ni filtre : sert a l'effacement. */
 List<Post> findAllByAuthor(String authorId);
 /** Les identifiants des publications PUBLIEES d'un auteur (P4), sans charger d'entite. */
 List<UUID> findPublishedIdsByAuthor(String authorId);
 /** Le nombre de publications deja epinglees par cet auteur (C6c P3, limite de trois). */
 long countPinnedByAuthor(String authorId);
 List<Post> findPublishedByIds(List<UUID> ids);List<Post> findPublishedByAuthor(String authorId,int limit);long countPublishedByAuthor(String authorId);List<Post> findPublishedByHashtag(String hashtag,int limit);List<Post> findPublishedByCatalogAsset(UUID catalogAssetId,int limit);
}
