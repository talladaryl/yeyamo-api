package com.yeyamo_mobile.api.content_service.infrastructure.persistence;
import java.util.*;import org.springframework.data.domain.PageRequest;import org.springframework.stereotype.Component;
import com.yeyamo_mobile.api.content_service.domain.model.*;import com.yeyamo_mobile.api.content_service.domain.port.PostRepository;
@Component
public class JpaPostRepositoryAdapter implements PostRepository{
 private final SpringPostRepository repo;public JpaPostRepositoryAdapter(SpringPostRepository r){repo=r;}
 public Post save(Post p){return domain(repo.save(entity(p)));}public Optional<Post> findById(UUID id){return repo.findById(id).map(this::domain);}
 public List<Post> findByAuthor(String a,int l){return repo.findByAuthorPinnedFirst(a,PostStatus.DELETED,PageRequest.of(0,l)).stream().map(this::domain).toList();}
 public List<Post> findAllByAuthor(String a){return repo.findByAuthorId(a).stream().map(this::domain).toList();}
 public long countPinnedByAuthor(String a){return repo.countByAuthorIdAndPinnedAtIsNotNull(a);}
 /** P4 : une projection d'identifiants, jamais des entites -- aucune collection LAZY touchee. */
 public List<UUID> findPublishedIdsByAuthor(String a){return repo.findPublishedIdsByAuthor(a,PostStatus.PUBLISHED);}

 public List<Post> findPublishedByIds(List<UUID> ids){if(ids==null||ids.isEmpty())return List.of();return repo.findByIdInAndStatusAndVisibility(ids,PostStatus.PUBLISHED,PostVisibility.PUBLIC).stream().map(this::domain).toList();}
 public List<Post> findPublishedByAuthor(String authorId,int limit){return repo.findByAuthorIdAndStatusAndVisibilityOrderByPublishedAtDesc(authorId,PostStatus.PUBLISHED,PostVisibility.PUBLIC,PageRequest.of(0,limit)).stream().map(this::domain).toList();}
 /** G3 R55. Le vrai nombre, sans plafond de page. */
 public long countPublishedByAuthor(String authorId){return repo.countByAuthorIdAndStatusAndVisibility(authorId,PostStatus.PUBLISHED,PostVisibility.PUBLIC);}
 public List<Post> findPublishedByHashtag(String h,int l){return repo.byHashtag(h,PostStatus.PUBLISHED,PostVisibility.PUBLIC,PageRequest.of(0,l)).stream().map(this::domain).toList();}
 public List<Post> findPublishedByCatalogAsset(UUID id,int l){return repo.findByCatalogAssetIdAndStatusAndVisibilityOrderByPublishedAtDesc(id,PostStatus.PUBLISHED,PostVisibility.PUBLIC,PageRequest.of(0,l)).stream().map(this::domain).toList();}
 private PostEntity entity(Post p){PostEntity e=new PostEntity();e.setId(p.getId());e.setAuthorId(p.getAuthorId());e.setCaption(p.getCaption());e.setStatus(p.getStatus());e.setVisibility(p.getVisibility());e.setCatalogAssetId(p.getCatalogAssetId());e.setReferenceType(p.getReferenceType());e.setReferenceId(p.getReferenceId());e.setTargetType(p.getTargetType());e.setTargetId(p.getTargetId());
  e.setMediaIds(new ArrayList<>(p.getMediaIds()));e.setHashtags(new LinkedHashSet<>(p.getHashtags()));e.setGeography(p.getGeography());e.setCreatedAt(p.getCreatedAt());e.setUpdatedAt(p.getUpdatedAt());e.setPublishedAt(p.getPublishedAt());e.setArchivedAt(p.getArchivedAt());e.setDeletedAt(p.getDeletedAt());e.setEditedAt(p.getEditedAt());e.setPinnedAt(p.getPinnedAt());e.setReferenceTitle(p.getReferenceTitle());e.setReferenceSubtype(p.getReferenceSubtype());e.setReferenceState(p.getReferenceState());e.setReferenceUpdatedAt(p.getReferenceUpdatedAt());e.setCommentsEnabled(p.isCommentsEnabled());e.setVersion(p.getVersion());return e;}
 private Post domain(PostEntity e){Post p=new Post();p.setId(e.getId());p.setAuthorId(e.getAuthorId());p.setCaption(e.getCaption());p.setStatus(e.getStatus());p.setVisibility(e.getVisibility());p.setCatalogAssetId(e.getCatalogAssetId());p.setReferenceType(e.getReferenceType());p.setReferenceId(e.getReferenceId());p.setTargetType(e.getTargetType());p.setTargetId(e.getTargetId());
  p.setMediaIds(e.getMediaIds());p.setHashtags(e.getHashtags());p.setGeography(e.getGeography());p.setCreatedAt(e.getCreatedAt());p.setUpdatedAt(e.getUpdatedAt());p.setPublishedAt(e.getPublishedAt());p.setArchivedAt(e.getArchivedAt());p.setDeletedAt(e.getDeletedAt());p.setEditedAt(e.getEditedAt());p.setPinnedAt(e.getPinnedAt());p.setReferenceTitle(e.getReferenceTitle());p.setReferenceSubtype(e.getReferenceSubtype());p.setReferenceState(e.getReferenceState());p.setReferenceUpdatedAt(e.getReferenceUpdatedAt());p.setCommentsEnabled(e.isCommentsEnabled());p.setVersion(e.getVersion());return p;}
}
