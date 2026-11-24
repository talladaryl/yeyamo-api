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
@Service
public class PostApplicationService{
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
 @Transactional public Post createDraft(String authorId,PostCommand c,String correlationId){validateTarget(c);validateReference(c);validateGeography(c);Post p=Post.draft(authorId,c.caption(),c.visibility(),c.catalogAssetId(),c.mediaIds(),c.hashtags());p.reference(c.referenceType(),c.referenceId());p.culturalTarget(c.targetType(),c.targetId());p.setGeography(geography(c));
  p=repository.save(p);outbox.append("content.post.created",p,correlationId,authorId);return p;}
 @Transactional public Post updateDraft(UUID id,String actorId,boolean admin,PostCommand c,String correlationId){validateTarget(c);validateReference(c);validateGeography(c);Post p=owned(id,actorId,admin);p.updateDraft(c.caption(),c.visibility(),c.catalogAssetId(),c.mediaIds(),c.hashtags());p.reference(c.referenceType(),c.referenceId());p.culturalTarget(c.targetType(),c.targetId());p.setGeography(geography(c));
  p=repository.save(p);outbox.append("content.post.updated",p,correlationId,actorId);return p;}
 @Transactional public Post publish(UUID id,String actorId,boolean admin,String correlationId){Post p=owned(id,actorId,admin);p.publish();p=repository.save(p);outbox.append("content.post.published",p,correlationId,actorId);return p;}
 @Transactional public Post changeVisibility(UUID id,String actorId,boolean admin,PostVisibility visibility,String correlationId){Post p=owned(id,actorId,admin);p.changeVisibility(visibility);p=repository.save(p);
  outbox.append("content.post.visibility_changed",p,correlationId,actorId);return p;}
 @Transactional public Post archive(UUID id,String actorId,boolean admin,String correlationId){Post p=owned(id,actorId,admin);p.archive();p=repository.save(p);outbox.append("content.post.archived",p,correlationId,actorId);return p;}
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
 @Transactional(readOnly=true)public Post myPost(UUID id,String actorId,boolean admin){return owned(id,actorId,admin);}
 @Transactional(readOnly=true)public List<Post> myPosts(String authorId,int limit){return repository.findByAuthor(authorId,cap(limit));}
 @Transactional(readOnly=true)public List<Post> publicPostsByIds(List<UUID> ids){if(ids==null||ids.isEmpty())return List.of();var ordered=ids.stream().filter(Objects::nonNull).distinct().limit(50).toList();var byId=repository.findPublishedByIds(ordered).stream().collect(java.util.stream.Collectors.toMap(Post::getId,java.util.function.Function.identity()));return ordered.stream().map(byId::get).filter(Objects::nonNull).toList();}
 @Transactional(readOnly=true)public List<Post> publicPostsByAuthor(String authorId,int limit){return repository.findPublishedByAuthor(authorId,cap(limit));}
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
 private void validateReference(PostCommand command){if(command.targetType()!=null)references.requireCultureTarget(command.targetType(),command.targetId());else references.requirePublic(command.referenceType(),command.referenceId());}
 private void validateGeography(PostCommand c){if(c.countryCode()==null||c.countryCode().isBlank())return;if(countries==null)throw new ContentException("COUNTRY_CONFIGURATION_UNAVAILABLE","Country validation is required for geolocated content");try{countries.validateFeature(c.countryCode(),CountryFeature.CONTENT_PUBLISHING);countries.validateCity(c.countryCode(),c.cityId());}catch(CountryConfigClient.CountryConfigException e){throw new ContentException("COUNTRY_CONFIGURATION_REJECTED",e.getMessage());}}
 private GeographicFields geography(PostCommand c){if(c.countryCode()==null||c.countryCode().isBlank())return null;GeographicFields g=new GeographicFields(c.countryCode());g.setLocation(c.adminLevel1Id(),c.adminLevel2Id(),c.cityId(),c.localityId());g.setCoordinates(c.latitude(),c.longitude());g.setLanguageCode(c.languageCode());return g;}
 private Post required(UUID id){return repository.findById(id).filter(p->p.getStatus()!=PostStatus.DELETED).orElseThrow(()->new ContentException("POST_NOT_FOUND","Post not found"));}
 private int cap(int limit){return Math.max(1,Math.min(limit,100));}private String normalizeTag(String v){if(v==null)return "";return (v.startsWith("#")?v.substring(1):v).toLowerCase(Locale.ROOT);}
}
