package com.yeyamo_mobile.api.content_service.domain.model;
import java.time.Instant;import java.util.*;
import com.yeyamo_mobile.shared.geography.GeographicFields;
public class Post{
 private UUID id;private String authorId;private String caption;private PostStatus status;private PostVisibility visibility;
 private UUID catalogAssetId;private PostReferenceType referenceType=PostReferenceType.NONE;private String referenceId;private CulturalTargetType targetType;private UUID targetId;private List<UUID> mediaIds=new ArrayList<>();private Set<String> hashtags=new LinkedHashSet<>();
 private GeographicFields geography;
 private Instant createdAt;private Instant updatedAt;private Instant publishedAt;private Instant archivedAt;private Instant deletedAt;private Instant editedAt;private long version;
 /** Epinglee sur le profil de son auteur depuis cet instant, ou jamais (C6c P3). */
 private Instant pinnedAt;
 /**
  * Le titre de l'element associe, copie a l'ecriture (C6c L2).
  *
  * <p>Nul quand la publication n'a pas d'association, ou quand elle date
  * d'avant la migration V16. Fige : un renommage ulterieur de l'element ne
  * reecrit pas ce que la publication annoncait.</p>
  */
 private String referenceTitle;
 /** T2-C 2.4 : `OUTING` ou `EVENT` pour une reference EVENT ; nul ailleurs. */
 private String referenceSubtype;
 /** Les commentaires sont ouverts, sauf si l'auteur les a fermes (C6c X3). */
 private boolean commentsEnabled=true;
 public static Post draft(String authorId,String caption,PostVisibility visibility,UUID catalogAssetId,Collection<UUID> mediaIds,Collection<String> hashtags){
  if(authorId==null||authorId.isBlank())throw new IllegalArgumentException("authorId is required");Post p=new Post();p.id=UUID.randomUUID();p.authorId=authorId;
  p.status=PostStatus.DRAFT;p.createdAt=Instant.now();p.updatedAt=p.createdAt;p.apply(caption,visibility,catalogAssetId,mediaIds,hashtags);return p;}
 public void updateDraft(String caption,PostVisibility visibility,UUID catalogAssetId,Collection<UUID> mediaIds,Collection<String> hashtags){
  requireStatus(PostStatus.DRAFT,"Only a draft can be edited");apply(caption,visibility,catalogAssetId,mediaIds,hashtags);}
 public void publish(){requireStatus(PostStatus.DRAFT,"Only a draft can be published");if((caption==null||caption.isBlank())&&mediaIds.isEmpty())throw new IllegalStateException("A post requires a caption or media");
  status=PostStatus.PUBLISHED;publishedAt=Instant.now();updatedAt=publishedAt;}
 public void changeVisibility(PostVisibility visibility){if(status!=PostStatus.DRAFT&&status!=PostStatus.PUBLISHED)throw new IllegalStateException("Visibility cannot be changed");
  this.visibility=visibility==null?PostVisibility.PUBLIC:visibility;updatedAt=Instant.now();}
/**
  * Archive une publication publiee, et la desepingle.
  *
  * <p>Le desepinglage est fait ici et non par l'appelant : une publication
  * archivee ne s'affiche plus sur le profil, donc une epingle qui lui survit
  * occuperait l'une des trois places sans que rien ne la montre, et l'auteur
  * n'aurait aucun moyen de la liberer.</p>
  */
 public void archive(){requireStatus(PostStatus.PUBLISHED,"Only a published post can be archived");status=PostStatus.ARCHIVED;archivedAt=Instant.now();updatedAt=archivedAt;pinnedAt=null;}
 /**
  * Sort une publication des archives et la rend a nouveau publiee (C6c X3).
  *
  * <p>Ne redonne pas l'epingle : l'archivage l'a retiree, et la rendre
  * automatiquement pourrait depasser la limite de trois si l'auteur en a
  * epingle d'autres entre-temps. L'auteur reepingle s'il le souhaite.</p>
  */
 public void unarchive(){requireStatus(PostStatus.ARCHIVED,"Only an archived post can be unarchived");status=PostStatus.PUBLISHED;archivedAt=null;updatedAt=Instant.now();}
 public void delete(){if(status==PostStatus.DELETED)return;status=PostStatus.DELETED;deletedAt=Instant.now();updatedAt=deletedAt;pinnedAt=null;}
 /**
  * Epingle la publication sur le profil de son auteur.
  *
  * <p>Seule une publication publiee peut l'etre : un brouillon n'est pas sur le
  * profil, une archivee en a ete retiree. Reepingler une publication deja
  * epinglee ne change pas {@code pinnedAt}, pour que l'ordre du profil ne soit
  * pas bouscule par un second appui -- et pour qu'un nouvel essai apres une
  * reponse perdue soit sans effet.</p>
  */
 public void pin(){requireStatus(PostStatus.PUBLISHED,"Only a published post can be pinned");if(pinnedAt==null){pinnedAt=Instant.now();updatedAt=pinnedAt;}}
 /** Retire l'epingle. Sans effet si la publication n'etait pas epinglee. */
 public void unpin(){if(pinnedAt==null)return;pinnedAt=null;updatedAt=Instant.now();}
 public boolean pinned(){return pinnedAt!=null;}
 /**
  * Ouvre ou ferme les commentaires (C6c X3).
  *
  * <p>Les commentaires deja ecrits restent lisibles : fermer n'efface rien, cela
  * empeche seulement d'en ajouter. Une publication supprimee n'a plus de
  * reglage a changer.</p>
  */
 public void setCommentsOpen(boolean open){if(status==PostStatus.DELETED)throw new IllegalStateException("A deleted post cannot be edited");if(commentsEnabled==open)return;commentsEnabled=open;updatedAt=Instant.now();}
 /**
  * Corrige la legende d'une publication deja ecrite.
  *
  * <p>Distinct de {@code updateDraft}, qui exige le statut DRAFT et reecrit
  * aussi la visibilite, les medias et les mots-dieses : ici seul le texte
  * change, et {@code editedAt} enregistre qu'il a change, ce que
  * {@code updatedAt} ne permet pas de savoir (il bouge aussi pour un
  * archivage ou un changement de visibilite).</p>
  *
  * <p>Une legende vide est acceptee <strong>si la publication porte au moins
  * un media</strong> : c'est la facon de retirer un texte d'une photo. Sur une
  * publication sans media, la vider ne laisserait rien a voir -- une carte
  * blanche dans le Feed. La regle est donc exactement celle de {@link #publish}
  * et le message est le meme, ce qui donne le code INVALID_POST_OPERATION du
  * GlobalExceptionHandler.</p>
  */
 public void editCaption(String caption){if(status==PostStatus.DELETED)throw new IllegalStateException("A deleted post cannot be edited");
  String next=trim(caption);if(next!=null&&next.length()>5000)throw new IllegalArgumentException("caption exceeds 5000 characters");
  if(next==null&&mediaIds.isEmpty())throw new IllegalStateException("A post requires a caption or media");
  this.caption=next;editedAt=Instant.now();updatedAt=editedAt;}
 public boolean publiclyVisible(){return status==PostStatus.PUBLISHED&&visibility==PostVisibility.PUBLIC;}
 private void apply(String caption,PostVisibility visibility,UUID catalogAssetId,Collection<UUID> mediaIds,Collection<String> hashtags){
  this.caption=trim(caption);if(this.caption!=null&&this.caption.length()>5000)throw new IllegalArgumentException("caption exceeds 5000 characters");
  this.visibility=visibility==null?PostVisibility.PUBLIC:visibility;this.catalogAssetId=catalogAssetId;this.mediaIds=uniqueMedia(mediaIds);this.hashtags=normalizeTags(hashtags);updatedAt=Instant.now();}
 public void reference(PostReferenceType type,String id){referenceType=type==null?PostReferenceType.NONE:type;referenceId=id==null||id.isBlank()?null:id.trim();if(referenceType==PostReferenceType.NONE&&referenceId!=null)throw new IllegalArgumentException("NONE reference cannot have id");if(referenceType!=PostReferenceType.NONE&&referenceId==null)throw new IllegalArgumentException("Reference id is required");if(referenceType==PostReferenceType.PLACE&&catalogAssetId==null)try{catalogAssetId=UUID.fromString(referenceId);}catch(IllegalArgumentException ignored){}}
 public void culturalTarget(CulturalTargetType type,UUID id){if(type==null&&id==null){targetType=null;targetId=null;return;}if(type==null||id==null)throw new IllegalArgumentException("Cultural target type and id must be supplied together");targetType=type;targetId=id;reference(PostReferenceType.CULTURE_CONTENT,id.toString());}
 private List<UUID> uniqueMedia(Collection<UUID> values){LinkedHashSet<UUID> ids=new LinkedHashSet<>();if(values!=null)values.stream().filter(Objects::nonNull).forEach(ids::add);
  if(ids.size()>10)throw new IllegalArgumentException("A post supports at most 10 media");return new ArrayList<>(ids);}
 private Set<String> normalizeTags(Collection<String> values){LinkedHashSet<String> tags=new LinkedHashSet<>();if(values!=null)for(String value:values){String tag=trim(value);
   if(tag==null)continue;tag=tag.startsWith("#")?tag.substring(1):tag;tag=tag.toLowerCase(Locale.ROOT);if(!tag.matches("[\\p{L}\\p{N}_-]{1,50}"))throw new IllegalArgumentException("Invalid hashtag: "+tag);tags.add(tag);}
  if(tags.size()>20)throw new IllegalArgumentException("A post supports at most 20 hashtags");return tags;}
 private void requireStatus(PostStatus expected,String message){if(status!=expected)throw new IllegalStateException(message);}
 private String trim(String v){return v==null||v.isBlank()?null:v.trim();}
 public UUID getId(){return id;}public void setId(UUID v){id=v;}public String getAuthorId(){return authorId;}public void setAuthorId(String v){authorId=v;}public String getCaption(){return caption;}public void setCaption(String v){caption=v;}
 public PostStatus getStatus(){return status;}public void setStatus(PostStatus v){status=v;}public PostVisibility getVisibility(){return visibility;}public void setVisibility(PostVisibility v){visibility=v;}
 public UUID getCatalogAssetId(){return catalogAssetId;}public void setCatalogAssetId(UUID v){catalogAssetId=v;}public PostReferenceType getReferenceType(){return referenceType;}public void setReferenceType(PostReferenceType v){referenceType=v==null?PostReferenceType.NONE:v;}public String getReferenceId(){return referenceId;}public void setReferenceId(String v){referenceId=v;}public CulturalTargetType getTargetType(){return targetType;}public void setTargetType(CulturalTargetType v){targetType=v;}public UUID getTargetId(){return targetId;}public void setTargetId(UUID v){targetId=v;}public List<UUID> getMediaIds(){return List.copyOf(mediaIds);}public void setMediaIds(Collection<UUID> v){mediaIds=v==null?new ArrayList<>():new ArrayList<>(v);}
 public Set<String> getHashtags(){return Collections.unmodifiableSet(new LinkedHashSet<>(hashtags));}public void setHashtags(Collection<String> v){hashtags=v==null?new LinkedHashSet<>():new LinkedHashSet<>(v);}
 public GeographicFields getGeography(){return geography;}public void setGeography(GeographicFields v){geography=v;}
 public Instant getCreatedAt(){return createdAt;}public void setCreatedAt(Instant v){createdAt=v;}public Instant getUpdatedAt(){return updatedAt;}public void setUpdatedAt(Instant v){updatedAt=v;}
 public Instant getPublishedAt(){return publishedAt;}public void setPublishedAt(Instant v){publishedAt=v;}public Instant getArchivedAt(){return archivedAt;}public void setArchivedAt(Instant v){archivedAt=v;}
 public Instant getDeletedAt(){return deletedAt;}public void setDeletedAt(Instant v){deletedAt=v;}
 public Instant getEditedAt(){return editedAt;}public void setEditedAt(Instant v){editedAt=v;}
 public long getVersion(){return version;}public void setVersion(long v){version=v;}
 public Instant getPinnedAt(){return pinnedAt;}public void setPinnedAt(Instant v){pinnedAt=v;}
 public String getReferenceTitle(){return referenceTitle;}
 public String getReferenceSubtype(){return referenceSubtype;}
 public void setReferenceSubtype(String value){this.referenceSubtype=value;}
 /** Tronque a la longueur de la colonne : un titre trop long ne doit pas faire echouer l'ecriture. */
 public void setReferenceTitle(String v){String t=trim(v);referenceTitle=t==null||t.length()<=200?t:t.substring(0,200);}
 public boolean isCommentsEnabled(){return commentsEnabled;}public void setCommentsEnabled(boolean v){commentsEnabled=v;}
}
