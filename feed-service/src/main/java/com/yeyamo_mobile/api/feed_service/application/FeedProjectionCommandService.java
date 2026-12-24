package com.yeyamo_mobile.api.feed_service.application;import java.time.Instant;import java.util.*;import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;import com.yeyamo_mobile.api.feed_service.application.port.*;import com.yeyamo_mobile.api.feed_service.domain.model.*;
@Service public class FeedProjectionCommandService{private final FeedProjectionPort projections;private final FeedCachePort cache;private final FeedOutboxPort outbox;private final HiddenAuthorCachePort hidden;
 @org.springframework.beans.factory.annotation.Autowired
 public FeedProjectionCommandService(FeedProjectionPort p,FeedCachePort c,FeedOutboxPort o,HiddenAuthorCachePort hidden){projections=p;cache=c;outbox=o;this.hidden=hidden;}
 /**
  * Sans cache de comptes masques : rien a oublier.
  *
  * <p>Les tests de projection n'en ont pas, et une projection n'a aucune raison
  * d'exiger un client HTTP pour s'executer.</p>
  */
 public FeedProjectionCommandService(FeedProjectionPort p,FeedCachePort c,FeedOutboxPort o){this(p,c,o,HiddenAuthorCachePort.NO_OP);}
 @Transactional public void content(String eventType,FeedPost post,String correlation){projections.savePost(post);cache.invalidate();outbox.append("feed.post.projected",post.postId().toString(),correlation,Map.of("postId",post.postId(),"available",post.available(),"sourceEvent",eventType));}
 @Transactional public void culture(CultureContentLink content,String correlation){projections.saveCultureContent(content);cache.invalidate();outbox.append("feed.culture_content.projected",content.contentId().toString(),correlation,Map.of("contentId",content.contentId(),"type",content.type(),"active",content.active()));}
 @Transactional public void mute(String viewer,String author,boolean muted){if(muted)projections.muteAuthor(viewer,author);else projections.unmuteAuthor(viewer,author);cache.invalidate();}
 /**
  * Projette un blocage, ou sa levee (H1.2).
  *
  * <p>Le cache du fil est invalide comme pour une mise en sourdine : une page
  * deja en cache contiendrait encore les publications du compte bloque.</p>
  */
 @Transactional public void block(String blocker,String blocked,boolean blockedOn){if(blockedOn)projections.blockAuthor(blocker,blocked);else projections.unblockAuthor(blocker,blocked);cache.invalidate();
  // La liste des deux comptes vient de changer : la servir encore montrerait
  // les publications d'un compte qu'ils viennent de bloquer (H1.2).
  hidden.forget(blocker);hidden.forget(blocked);}
 /**
  * Enregistre l'avis du porteur sur une publication.
  *
  * <p>{@code NOT_INTERESTED} n'ecrit rien dans {@code feed_signals} : ecarter
  * une publication ne doit pas peser contre son auteur, dont les autres
  * publications restent visibles. {@code INTERESTED} alimente l'affinite par
  * le meme poids qu'un « j'aime », parce que c'est le meme geste exprime
  * autrement.</p>
  *
  * <p>Le cache est invalide comme il l'est pour un auteur masque : la page
  * mise en cache precede l'avis et contiendrait encore la publication.</p>
  */
 /**
  * Suppression demandee : les publications de cet auteur quittent les deux
  * audiences, celles d'aujourd'hui comme celles de demain.
  *
  * <p>Par auteur et non par publication : un jeton d'acces reste valide jusqu'a
  * trente minutes apres la desactivation, donc une publication peut encore etre
  * projetee apres l'evenement.</p>
  *
  * @return vrai si l'etat a bien ete ecrit
  */
 @Transactional public boolean maskAuthor(String author,Instant occurredAt){return applyLifecycle(author,occurredAt,true,false);}

 /** Suppression annulee : les publications redeviennent visibles telles quelles. */
 @Transactional public boolean unmaskAuthor(String author,Instant occurredAt){return applyLifecycle(author,occurredAt,false,false);}

 /**
  * Effacement : l'auteur reste masque et devient absorbant, et les donnees de
  * personnalisation du spectateur sont supprimees.
  *
  * <p>Les publications, elles, disparaissent par
  * {@code content.post.deleted} : content-service en emet un par publication,
  * et {@code savePost} met alors {@code available} a faux. Rien n'est donc
  * supprime ici cote publications.</p>
  */
 @Transactional public void eraseAuthor(String author,Instant occurredAt){
  if(!applyLifecycle(author,occurredAt,true,true))return;
  int signals=projections.deleteViewerSignals(author);
  int feedback=projections.deleteViewerFeedback(author);
  cache.invalidate();
  outbox.append("feed.account.erased",author,null,Map.of("authUserId",author,"signals",signals,"feedback",feedback));}

 /**
  * Ecrit l'etat de cycle de vie, si cet evenement n'est pas perime.
  *
  * <p>Ceinture par-dessus la bretelle de la cle de partition : les trois
  * evenements d'un compte partagent la meme cle Kafka, donc la meme partition,
  * donc l'ordre -- mais une reprise ou un rejeu manuel peut encore inverser
  * deux messages. Un evenement anterieur au dernier applique est ignore, et un
  * auteur efface est absorbant.</p>
  */
 private boolean applyLifecycle(String author,Instant occurredAt,boolean masked,boolean erased){
  if(author==null||author.isBlank())return false;
  AuthorLifecycleState current=projections.authorLifecycle(author);
  if(!current.accepts(occurredAt))return false;
  Instant cursor=occurredAt!=null?occurredAt:current.lastEventAt();
  projections.saveAuthorLifecycle(author,masked,erased||current.erased(),cursor);
  // Les pages en cache precedent l'evenement et contiendraient encore les
  // publications de cet auteur.
  cache.invalidate();
  return true;}

 @Transactional public void feedback(String viewer,UUID postId,PostFeedbackSignal signal){projections.recordFeedback(viewer,postId,signal);
  if(signal==PostFeedbackSignal.INTERESTED)projections.adjustSignal(viewer,postId,2);
  cache.invalidate();
  outbox.append("feed.post.feedback_recorded",postId.toString(),null,Map.of("postId",postId,"signal",signal.name()));}
 @Transactional public void interaction(String eventType,UUID postId,String user,String correlation){FeedMetric m=projections.metric(postId);long l=0,c=0,s=0,f=0;double weight=0;
  switch(eventType){case"interaction.like.added"->{l=1;weight=2;}case"interaction.like.removed"->{l=-1;weight=-2;}case"interaction.favorite.added"->{f=1;weight=3;}case"interaction.favorite.removed"->{f=-1;weight=-3;}case"interaction.comment.created"->{c=1;weight=1;}case"interaction.comment.deleted"->c=-1;case"interaction.post.shared"->{s=1;weight=2;}default->{return;}}
  projections.saveMetric(m.adjust(l,c,s,f));if(user!=null&&!user.isBlank()&&weight!=0)projections.adjustSignal(user,postId,weight);cache.invalidate();outbox.append("feed.metrics.updated",postId.toString(),correlation,Map.of("postId",postId,"sourceEvent",eventType));}}
