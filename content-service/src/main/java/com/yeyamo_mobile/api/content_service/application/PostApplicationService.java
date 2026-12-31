package com.yeyamo_mobile.api.content_service.application;
import java.util.*;import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;import org.springframework.beans.factory.annotation.Autowired;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;import com.yeyamo_mobile.api.content_service.application.port.ReferenceVisibilityPort;import com.yeyamo_mobile.api.content_service.domain.model.*;
import java.time.Instant;import java.util.Objects;
import com.yeyamo_mobile.api.content_service.domain.port.AuthorLifecycleState;
import com.yeyamo_mobile.api.content_service.domain.port.DeactivatedAuthorRepository;
import com.yeyamo_mobile.api.content_service.domain.port.PostRepository;
import com.yeyamo_mobile.shared.country.CountryConfigClient;
import com.yeyamo_mobile.shared.country.CountryConfigClient.CountryFeature;
import com.yeyamo_mobile.shared.geography.GeographicFields;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.PostCreateIdempotencyEntity;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.PostCreateIdempotencyRepository;
@Service
public class PostApplicationService{
 private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(PostApplicationService.class);
 private final PostRepository repository;private final ContentOutboxPort outbox;private final ReferenceVisibilityPort references;private final CountryConfigClient countries;
 /**
  * Les auteurs desactives.
  *
  * <p>Injecte par mutateur et non par constructeur : trois classes de tests
  * construisent ce service positionnellement, et un parametre de plus les
  * casserait. {@code required = true} : si le bean manque, le contexte Spring
  * refuse de demarrer.</p>
  */
 private DeactivatedAuthorRepository deactivatedAuthors;
 public PostApplicationService(PostRepository r,ContentOutboxPort o,ReferenceVisibilityPort references){this(r,o,references,null);}
 @Autowired public PostApplicationService(PostRepository r,ContentOutboxPort o,ReferenceVisibilityPort references,CountryConfigClient countries){repository=r;outbox=o;this.references=references;this.countries=countries;}
 @Autowired(required=true) public void setDeactivatedAuthors(DeactivatedAuthorRepository value){deactivatedAuthors=value;}

 /**
  * Les cles d'idempotence des creations de publication (R1).
  *
  * <p>Injecte par mutateur et {@code required = false}, pour la meme raison que
  * {@code deactivatedAuthors} : plusieurs tests construisent ce service
  * positionnellement. Absent, l'idempotence est simplement inactive -- et c'est
  * acceptable ici, contrairement au filtrage par auteur : au pire une publication
  * est creee deux fois, ce qui etait le comportement d'avant R1, alors qu'un
  * filtrage absent exposerait du contenu qui doit rester cache.</p>
  */
 private PostCreateIdempotencyRepository idempotencyRecords;
 @Autowired(required=false) public void setIdempotencyRecords(PostCreateIdempotencyRepository value){idempotencyRecords=value;}
 /**
  * Le depot des auteurs desactives, ou un echec bruyant.
  *
  * <p>Jamais de repli silencieux : sans ce depot, le filtrage par auteur serait
  * desactive et le contenu d'un compte en attente de suppression resterait
  * visible de tous. Mieux vaut echouer a l'endroit exact.</p>
  */
 private DeactivatedAuthorRepository deactivatedAuthors(){
  return Objects.requireNonNull(deactivatedAuthors,
    "DeactivatedAuthorRepository est absent : le contenu d'un compte en attente de suppression "
    +"resterait visible. Verifiez l'injection de PostApplicationService.");}
 /** Conserve pour les appelants qui n'ont pas de cle. */
 @Transactional public Post createDraft(String authorId,PostCommand c,String correlationId){
  return createDraft(authorId,c,correlationId,null);}

 /**
  * Cree un brouillon, une seule fois par cle.
  *
  * <p>Meme contrat que {@code StoryService.create} : la cle est portee par
  * {@code (author_id, idempotency_key)}, et rejouer la meme cle rend le brouillon
  * existant <strong>sans rien ecrire</strong> -- ni ligne, ni evenement. C'est ce qui
  * permet au mobile de reessayer apres une reponse perdue sans publier deux fois.</p>
  *
  * <p>La cle est ignoree si elle est vide : une chaine blanche n'est pas une cle, et
  * la traiter comme telle ferait de toutes les publications sans cle des doublons
  * les unes des autres.</p>
  */
 @Transactional public Post createDraft(String authorId,PostCommand c,String correlationId,String idempotencyKey){
  String normalizedKey=idempotencyKey==null?null:idempotencyKey.trim();
  boolean keyed=idempotencyRecords!=null&&normalizedKey!=null&&!normalizedKey.isEmpty();
  if(keyed){
   Post existing=idempotencyRecords.findByAuthorIdAndIdempotencyKey(authorId,normalizedKey)
     .flatMap(record->repository.findById(record.getPostId()))
     .orElse(null);
   if(existing!=null){
    log.info("event=POST_CREATE_IDEMPOTENT_REPLAY postId={} authorId={} correlationId={}",
      existing.getId(),authorId,correlationId);
    return existing;}}
  validateTarget(c);requireOwnedMedia(c,authorId);String referenceTitle=validateReference(c);validateGeography(c);Post p=Post.draft(authorId,c.caption(),c.visibility(),c.catalogAssetId(),c.mediaIds(),c.hashtags());p.reference(c.referenceType(),c.referenceId());p.culturalTarget(c.targetType(),c.targetId());p.setReferenceTitle(referenceTitle);p.setReferenceSubtype(c.referenceSubtype());p.setGeography(geography(c));
  p=repository.save(p);outbox.append("content.post.created",p,correlationId,authorId);
  if(keyed)idempotencyRecords.save(PostCreateIdempotencyEntity.of(authorId,normalizedKey,p.getId()));
  return p;}
 @Transactional public Post updateDraft(UUID id,String actorId,boolean admin,PostCommand c,String correlationId){validateTarget(c);requireOwnedMedia(c,actorId);String referenceTitle=validateReference(c);validateGeography(c);Post p=owned(id,actorId,admin);p.updateDraft(c.caption(),c.visibility(),c.catalogAssetId(),c.mediaIds(),c.hashtags());p.reference(c.referenceType(),c.referenceId());p.culturalTarget(c.targetType(),c.targetId());p.setReferenceTitle(referenceTitle);p.setReferenceSubtype(c.referenceSubtype());p.setGeography(geography(c));
  p=repository.save(p);outbox.append("content.post.updated",p,correlationId,actorId);return p;}
 /**
  * Publie un brouillon, de facon idempotente (R1).
  *
  * <p>Republier une publication deja publiee la rend telle quelle, sans toucher a
  * {@code publishedAt} et <strong>sans reemettre</strong>
  * {@code content.post.published} : la projection du Feed consomme cet evenement, et
  * un second passage recreerait la carte. Avant R1, {@code Post.publish()} levait
  * {@code IllegalStateException} -- traduit en erreur pour une personne qui avait
  * simplement reessaye apres une reponse perdue, alors que le resultat voulu etait
  * deja atteint.</p>
  *
  * <p>Un autre etat -- archivee, supprimee -- reste un refus : ce ne sont pas des
  * nouveaux essais d'une publication, ce sont des operations impossibles.</p>
  */
 @Transactional public Post publish(UUID id,String actorId,boolean admin,String correlationId){
  Post p=owned(id,actorId,admin);
  if(p.getStatus()==PostStatus.PUBLISHED){
   log.info("event=POST_PUBLISH_IDEMPOTENT_REPLAY postId={} actorId={} correlationId={}",id,actorId,correlationId);
   return p;}
  p.publish();p=repository.save(p);outbox.append("content.post.published",p,correlationId,actorId);return p;}
 @Transactional public Post changeVisibility(UUID id,String actorId,boolean admin,PostVisibility visibility,String correlationId){Post p=owned(id,actorId,admin);p.changeVisibility(visibility);p=repository.save(p);
  outbox.append("content.post.visibility_changed",p,correlationId,actorId);return p;}
 @Transactional public Post archive(UUID id,String actorId,boolean admin,String correlationId){Post p=owned(id,actorId,admin);p.archive();p=repository.save(p);outbox.append("content.post.archived",p,correlationId,actorId);return p;}
 /** Le nombre d'epingles qu'un auteur peut poser sur son profil (C6c P3). */
 public static final int MAX_PINNED_POSTS=3;
 /**
  * Sort une publication des archives (C6c X3).
  *
  * <p>Emet {@code content.post.published}, et non un type nouveau : la
  * publication redevient exactement ce qu'elle etait avant l'archivage, et c'est
  * l'evenement que le Feed, les notifications et la recherche savent deja lire.
  * Leur projection recalcule la visibilite a partir du statut porte par le
  * message, donc la carte reapparait sans qu'aucun consommateur ne change. Un
  * type inconnu, lui, serait acquitte puis ignore, et la publication resterait
  * invisible dans le Feed.</p>
  */
 @Transactional public Post unarchive(UUID id,String actorId,boolean admin,String correlationId){Post p=owned(id,actorId,admin);
  if(p.getStatus()==PostStatus.PUBLISHED){
   log.info("event=POST_UNARCHIVE_IDEMPOTENT_REPLAY postId={} actorId={} correlationId={}",id,actorId,correlationId);
   return p;}
  p.unarchive();p=repository.save(p);outbox.append("content.post.published",p,correlationId,actorId);return p;}
 /**
  * Epingle une publication sur le profil de son auteur (C6c P3).
  *
  * <p>La limite de trois est comptee <strong>dans la transaction</strong>, sur
  * l'auteur de la publication et non sur l'appelant : un moderateur qui agirait
  * sur la publication d'autrui ne doit pas consommer ses propres epingles.</p>
  *
  * <p>Epingler une publication deja epinglee rend la publication telle quelle,
  * sans toucher a {@code pinnedAt} ni consommer une place : c'est un nouvel essai,
  * pas une seconde epingle.</p>
  */
 @Transactional public Post pin(UUID id,String actorId,boolean admin,String correlationId){Post p=owned(id,actorId,admin);
  if(p.pinned())return p;
  if(repository.countPinnedByAuthor(p.getAuthorId())>=MAX_PINNED_POSTS)
   throw new ContentException("PIN_LIMIT_REACHED","Vous pouvez épingler 3 publications au maximum.");
  p.pin();p=repository.save(p);outbox.append("content.post.updated",p,correlationId,actorId);return p;}
 /** Retire l'epingle. Rejouable : une publication non epinglee est rendue telle quelle. */
 @Transactional public Post unpin(UUID id,String actorId,boolean admin,String correlationId){Post p=owned(id,actorId,admin);
  if(!p.pinned())return p;
  p.unpin();p=repository.save(p);outbox.append("content.post.updated",p,correlationId,actorId);return p;}
 /**
  * Ouvre ou ferme les commentaires d'une publication (C6c X3).
  *
  * <p>Les commentaires deja ecrits ne sont pas touches : ils restent lisibles.
  * Seul l'ajout est refuse, et il l'est par interaction-service, qui lit cet
  * etat avant d'ecrire.</p>
  */
 @Transactional public Post setCommentsEnabled(UUID id,String actorId,boolean admin,boolean enabled,String correlationId){Post p=owned(id,actorId,admin);
  if(p.isCommentsEnabled()==enabled)return p;
  p.setCommentsOpen(enabled);p=repository.save(p);outbox.append("content.post.updated",p,correlationId,actorId);return p;}
 /**
  * Corrige la legende d'une publication. Seul l'auteur (ou un moderateur) le
  * peut : {@code owned} repond POST_NOT_FOUND (404) sur une publication
  * inconnue ou deja supprimee, et POST_FORBIDDEN (403) sinon.
  */
 @Transactional public Post editCaption(UUID id,String actorId,boolean admin,String caption,String correlationId){Post p=owned(id,actorId,admin);
  String trimmed=caption==null||caption.isBlank()?null:caption.trim();
  // Code dedie, et non le IllegalArgumentException du domaine : le mobile
  // affiche une phrase precise sous le champ, et l'advice traduit
  // INVALID_POST_OPERATION en message generique.
  if(trimmed!=null&&trimmed.length()>5000)throw new ContentException("CAPTION_TOO_LONG","caption exceeds 5000 characters");
  p.editCaption(trimmed);p=repository.save(p);
  // Meme evenement que la mise a jour d'un brouillon : la projection du Feed
  // sait deja le consommer, et elle reecrit la legende et editedAt.
  outbox.append("content.post.updated",p,correlationId,actorId);return p;}
 /**
  * Supprime une publication, de facon idempotente.
  *
  * <p>Un second appel repond 204 sans reemettre d'evenement : le mobile retire
  * la carte localement et peut rejouer l'appel apres une coupure reseau, et le
  * 404 que renvoyait {@code required()} sur une publication deja supprimee
  * faisait apparaitre une erreur alors que le resultat voulu etait atteint. Le
  * controle d'auteur passe avant, pour qu'un tiers obtienne 403 et non 204.</p>
  */
 @Transactional public void delete(UUID id,String actorId,boolean admin,String correlationId){
  Post p=repository.findById(id).orElseThrow(()->new ContentException("POST_NOT_FOUND","Post not found"));
  if(!admin&&!p.getAuthorId().equals(actorId))throw new ContentException("POST_FORBIDDEN","Only the author can modify this post");
  if(p.getStatus()==PostStatus.DELETED)return;
  p.delete();p=repository.save(p);outbox.append("content.post.deleted",p,correlationId,actorId);}
 /**
  * Une publication publique, par son identifiant.
  *
  * <p>Ce chemin ne passe pas par les requetes porteuses du NOT EXISTS : il lit
  * la ligne directement. L'exclusion de l'auteur desactive doit donc etre
  * explicite ici, sinon un ancien lien continuerait d'ouvrir la publication
  * d'un compte en attente de suppression.</p>
  */
 @Transactional(readOnly=true)public Post publicPost(UUID id){Post p=required(id);
  if(!p.publiclyVisible()||authorDeactivated(p.getAuthorId()))throw new ContentException("POST_NOT_FOUND","Post not found");return p;}
 @Transactional(readOnly=true)public Post internalPost(UUID id){return required(id);}

 /**
  * AP 1.2. La verification de propriete d'un media.
  *
  * <p>Injectee par mutateur et {@code required = false} : plusieurs tests
  * construisent ce service positionnellement. Absente, aucun rattachement n'est
  * verifie -- le comportement d'avant.</p>
  */
 private com.yeyamo_mobile.api.content_service.infrastructure.client.MediaOwnershipClient mediaOwnership;
 @org.springframework.beans.factory.annotation.Autowired(required=false)
 public void setMediaOwnership(com.yeyamo_mobile.api.content_service.infrastructure.client.MediaOwnershipClient value){mediaOwnership=value;}

 /**
  * Refuse un media qui n'appartient pas a l'auteur (AP 1.2).
  *
  * <p>{@code mediaIds} arrivait du client et partait tel quel dans
  * {@code Post.draft} : n'importe qui pouvait publier la photo de n'importe qui
  * en citant son identifiant, qu'il suffisait d'avoir vu dans une URL de
  * contenu.</p>
  */
 private void requireOwnedMedia(PostCommand command,String authorId){
  if(mediaOwnership==null||command==null)return;
  mediaOwnership.requireOwnedMedia(command.mediaIds(),authorId);
 }

 /**
  * Les identifiants des publications PUBLIEES d'un auteur (P4).
  *
  * <p>interaction-service s'en sert pour compter les j'aime RECUS par ce compte :
  * les j'aime vivent chez lui, l'auteur d'une publication vit ici. Aucune entite
  * n'est chargee -- une projection d'identifiants, et rien d'autre.</p>
  */
 @Transactional(readOnly=true)public java.util.List<UUID> publishedPostIdsOf(String authorId){
  if(authorId==null||authorId.isBlank())return java.util.List.of();
  return repository.findPublishedIdsByAuthor(authorId.trim());
 }

 /**
  * Les publications PUBLIEES d'un lot, pour une projection qui doit se rattraper
  * (3b.1 a).
  *
  * <p>Seules les publiees : une projection de fil ne montre qu'elles, et rendre
  * un brouillon ouvrirait une fuite sans aucun usage.</p>
  */
 @Transactional(readOnly=true)public java.util.List<Post> internalReferences(java.util.List<UUID> ids){
  return ids==null||ids.isEmpty()?java.util.List.of():repository.findPublishedByIds(ids);}
 @Transactional(readOnly=true)public Post myPost(UUID id,String actorId,boolean admin){return owned(id,actorId,admin);}
 @Transactional(readOnly=true)public List<Post> myPosts(String authorId,int limit){return repository.findByAuthor(authorId,cap(limit));}
 @Transactional(readOnly=true)public List<Post> publicPostsByIds(List<UUID> ids){if(ids==null||ids.isEmpty())return List.of();var ordered=ids.stream().filter(Objects::nonNull).distinct().limit(50).toList();var byId=repository.findPublishedByIds(ordered).stream().collect(java.util.stream.Collectors.toMap(Post::getId,java.util.function.Function.identity()));return ordered.stream().map(byId::get).filter(Objects::nonNull).toList();}
 @Transactional(readOnly=true)public List<Post> publicPostsByAuthor(String authorId,int limit){return repository.findPublishedByAuthor(authorId,cap(limit));}
 /** G3 R55. Le nombre de publications publiques de cet auteur, sans plafond. */
 @Transactional(readOnly=true)public long countPublicPostsByAuthor(String authorId){return repository.countPublishedByAuthor(authorId);}
 @Transactional(readOnly=true)public List<Post> byHashtag(String hashtag,int limit){return repository.findPublishedByHashtag(normalizeTag(hashtag),cap(limit));}
 @Transactional(readOnly=true)public List<Post> byCatalogAsset(UUID assetId,int limit){return repository.findPublishedByCatalogAsset(assetId,cap(limit));}
 /**
  * Suppression demandee : toutes les publications de cet auteur deviennent
  * invisibles, celles d'aujourd'hui comme celles de demain.
  *
  * <p>Par auteur et non par publication : un jeton d'acces reste valide jusqu'a
  * trente minutes apres la desactivation, donc l'auteur peut encore publier.
  * Marquer les publications une a une laisserait passer ces dernieres.</p>
  *
  * <p>Rien n'est detruit, et l'auteur continue de voir ses propres
  * publications par {@code /posts/me} : la reactivation doit etre
  * comprehensible.</p>
  */
 @Transactional public boolean maskAuthor(String authorId,Instant occurredAt){return applyLifecycle(authorId,occurredAt,true,false);}

 /** Suppression annulee : les publications redeviennent visibles telles quelles. */
 @Transactional public boolean unmaskAuthor(String authorId,Instant occurredAt){return applyLifecycle(authorId,occurredAt,false,false);}

 /**
  * Ecrit l'etat de cycle de vie, si cet evenement n'est pas perime.
  *
  * <p>Ceinture par-dessus la bretelle de la cle de partition : les trois
  * evenements d'un compte partagent la meme cle Kafka, donc la meme partition,
  * donc l'ordre -- mais une reprise, un rejeu manuel ou un changement du nombre
  * de partitions peut encore inverser deux messages. Un evenement anterieur au
  * dernier applique est donc ignore, et un auteur efface est absorbant.</p>
  *
  * @return vrai si l'etat a bien ete ecrit
  */
 private boolean applyLifecycle(String authorId,Instant occurredAt,boolean masked,boolean erased){
  if(authorId==null||authorId.isBlank())return false;
  AuthorLifecycleState current=deactivatedAuthors().state(authorId);
  if(!current.accepts(occurredAt))return false;
  Instant cursor=occurredAt!=null?occurredAt:current.lastEventAt();
  deactivatedAuthors().save(authorId,masked,erased||current.erased(),cursor);
  return true;}

 /**
  * Effacement : suppression douce de toutes les publications de l'auteur.
  *
  * <p>Reutilise {@code Post.delete()} et l'evenement
  * {@code content.post.deleted} de X3, un par publication, pour que les
  * projections en aval — le Feed, les interactions — se mettent a jour par le
  * chemin qu'elles connaissent deja.</p>
  *
  * <p>Rejouable : {@code Post.delete()} ne fait rien sur une publication deja
  * supprimee, et aucun evenement n'est alors emis. L'auteur reste marque comme
  * desactive, pour que rien ne reapparaisse si un evenement arrive en
  * retard.</p>
  *
  * @return le nombre de publications effectivement supprimees par cet appel
  */
 @Transactional public int eraseAuthorContent(String authorId,String correlationId,Instant occurredAt){
  if(authorId==null||authorId.isBlank())return 0;
  // L'auteur reste masque et devient absorbant : aucun evenement ulterieur ne
  // redonnera de la visibilite a ses publications.
  if(!applyLifecycle(authorId,occurredAt,true,true))return 0;
  int deleted=0;
  for(Post post:repository.findAllByAuthor(authorId)){
   if(post.getStatus()==PostStatus.DELETED)continue;
   post.delete();repository.save(post);
   outbox.append("content.post.deleted",post,correlationId,authorId);
   deleted++;}
  return deleted;}

 private boolean authorDeactivated(String authorId){return deactivatedAuthors().isDeactivated(authorId);}

 private Post owned(UUID id,String actor,boolean admin){Post p=required(id);if(!admin&&!p.getAuthorId().equals(actor))throw new ContentException("POST_FORBIDDEN","Only the author can modify this post");return p;}
 private void validateTarget(PostCommand command){if((command.targetType()==null)!=(command.targetId()==null))throw new ContentException("CULTURE_TARGET_INVALID","targetType and targetId must be supplied together");if(command.targetType()!=null&&command.referenceType()!=PostReferenceType.CULTURE_CONTENT&&command.referenceType()!=PostReferenceType.NONE)throw new ContentException("CULTURE_TARGET_INVALID","A cultural target requires a CULTURE_CONTENT reference");}
 /**
  * Verifie l'element associe et rend son titre (C6c L2).
  *
  * <p>Le titre vient de la reponse que cette verification lit deja : il est
  * copie une fois, a l'ecriture, et le fil n'a donc aucun appel a faire pour
  * afficher « Voir la recette -- Ndole ». Un brouillon modifie reprend le titre
  * de sa nouvelle reference ; une publication publiee n'a aucun endpoint qui
  * change sa reference, donc son titre est fige.</p>
  *
  * @return le titre, ou null quand il n'y a pas d'association ou pas de titre
  */
 private String validateReference(PostCommand command){
  if(command.targetType()!=null)return references.resolveCultureTargetTitle(command.targetType(),command.targetId());
  return references.resolveTitle(command.referenceType(),command.referenceId());}
 private void validateGeography(PostCommand c){if(c.countryCode()==null||c.countryCode().isBlank())return;if(countries==null)throw new ContentException("COUNTRY_CONFIGURATION_UNAVAILABLE","Country validation is required for geolocated content");try{countries.validateFeature(c.countryCode(),CountryFeature.CONTENT_PUBLISHING);countries.validateCity(c.countryCode(),c.cityId());}catch(CountryConfigClient.CountryConfigException e){throw new ContentException("COUNTRY_CONFIGURATION_REJECTED",e.getMessage());}}
 private GeographicFields geography(PostCommand c){if(c.countryCode()==null||c.countryCode().isBlank())return null;GeographicFields g=new GeographicFields(c.countryCode());g.setLocation(c.adminLevel1Id(),c.adminLevel2Id(),c.cityId(),c.localityId());g.setCoordinates(c.latitude(),c.longitude());g.setLanguageCode(c.languageCode());return g;}
 private Post required(UUID id){return repository.findById(id).filter(p->p.getStatus()!=PostStatus.DELETED).orElseThrow(()->new ContentException("POST_NOT_FOUND","Post not found"));}
 private int cap(int limit){return Math.max(1,Math.min(limit,100));}private String normalizeTag(String v){if(v==null)return "";return (v.startsWith("#")?v.substring(1):v).toLowerCase(Locale.ROOT);}
}
