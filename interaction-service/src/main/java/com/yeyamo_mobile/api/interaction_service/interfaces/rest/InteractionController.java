package com.yeyamo_mobile.api.interaction_service.interfaces.rest;
import java.util.*;import org.springframework.http.*;import org.springframework.security.core.*;import org.springframework.validation.annotation.Validated;import org.springframework.web.bind.annotation.*;
import com.yeyamo_mobile.api.interaction_service.application.*;import com.yeyamo_mobile.api.interaction_service.domain.model.RelationType;import com.yeyamo_mobile.api.interaction_service.domain.model.ReviewTargetType;
import io.swagger.v3.oas.annotations.*;import io.swagger.v3.oas.annotations.security.SecurityRequirement;import io.swagger.v3.oas.annotations.tags.Tag;import jakarta.validation.Valid;import jakarta.validation.constraints.*;
@RestController @RequestMapping("/api/v1/interactions")@Validated @Tag(name="Interactions",description="Likes, comments, favorites and shares")
public class InteractionController{
 private final InteractionCommandService commands;private final InteractionQueryService queries;private final CommentLikeService commentLikes;private final VerifiedReviewService verifiedReviews;
 /** T2-A 2.2. Les comptes bloques, dans les deux sens : leurs commentaires ne s'affichent pas. */
 private final com.yeyamo_mobile.api.interaction_service.infrastructure.client.HiddenAuthorClient hiddenAuthors;
 /** P4. Le total des j'aime recus, calcule et mis en cache par ce service. */
 private final LikesReceivedService likesReceivedService;
 public InteractionController(InteractionCommandService c,InteractionQueryService q,CommentLikeService commentLikes,VerifiedReviewService verifiedReviews,
   com.yeyamo_mobile.api.interaction_service.infrastructure.client.HiddenAuthorClient hiddenAuthors,
   LikesReceivedService likesReceivedService){commands=c;queries=q;this.commentLikes=commentLikes;this.verifiedReviews=verifiedReviews;this.hiddenAuthors=hiddenAuthors;this.likesReceivedService=likesReceivedService;}
 @PutMapping("/posts/{postId}/like")@Operation(summary="Like a post",security=@SecurityRequirement(name="bearerAuth"))
 public CommandResponse like(@PathVariable UUID postId,@RequestHeader("Idempotency-Key")@NotBlank String key,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return CommandResponse.from(commands.addRelation(postId,auth.getName(),RelationType.LIKE,key,correlation));}
 @DeleteMapping("/posts/{postId}/like")@Operation(summary="Remove a like",security=@SecurityRequirement(name="bearerAuth"))
 public CommandResponse unlike(@PathVariable UUID postId,@RequestHeader("Idempotency-Key")@NotBlank String key,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return CommandResponse.from(commands.removeRelation(postId,auth.getName(),RelationType.LIKE,key,correlation));}
 @PutMapping("/posts/{postId}/favorite")@Operation(summary="Save a post",security=@SecurityRequirement(name="bearerAuth"))
 public CommandResponse favorite(@PathVariable UUID postId,@RequestHeader("Idempotency-Key")@NotBlank String key,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return CommandResponse.from(commands.addRelation(postId,auth.getName(),RelationType.FAVORITE,key,correlation));}
 @DeleteMapping("/posts/{postId}/favorite")@Operation(summary="Remove a saved post",security=@SecurityRequirement(name="bearerAuth"))
 public CommandResponse unfavorite(@PathVariable UUID postId,@RequestHeader("Idempotency-Key")@NotBlank String key,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return CommandResponse.from(commands.removeRelation(postId,auth.getName(),RelationType.FAVORITE,key,correlation));}
 @PostMapping("/posts/{postId}/view")@ResponseStatus(HttpStatus.NO_CONTENT)@Operation(summary="Record one persisted post view for the authenticated viewer",security=@SecurityRequirement(name="bearerAuth"))
 public void recordView(@PathVariable UUID postId,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){commands.recordPostView(postId,auth.getName(),correlation);}
 @PostMapping("/posts/{postId}/comments")@ResponseStatus(HttpStatus.CREATED)@Operation(summary="Comment a post",security=@SecurityRequirement(name="bearerAuth"))
 public CommentResponse comment(@PathVariable UUID postId,@Valid@RequestBody CommentRequest request,@RequestHeader("Idempotency-Key")@NotBlank String key,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){
  return CommentResponse.from(commands.addComment(postId,request.parentId(),auth.getName(),request.body(),key,correlation));}
 @PutMapping("/comments/{id}")@Operation(summary="Edit a comment",security=@SecurityRequirement(name="bearerAuth"))
 public CommentResponse edit(@PathVariable UUID id,@Valid@RequestBody CommentRequest request,@RequestHeader("Idempotency-Key")@NotBlank String key,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){
  return CommentResponse.from(commands.updateComment(id,auth.getName(),admin(auth),request.body(),key,correlation));}
 @DeleteMapping("/comments/{id}")@ResponseStatus(HttpStatus.NO_CONTENT)@Operation(summary="Soft-delete a comment",security=@SecurityRequirement(name="bearerAuth"))
 public void delete(@PathVariable UUID id,@RequestHeader("Idempotency-Key")@NotBlank String key,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){commands.deleteComment(id,auth.getName(),admin(auth),key,correlation);}
 @PostMapping("/posts/{postId}/shares")@ResponseStatus(HttpStatus.CREATED)@Operation(summary="Share a post",security=@SecurityRequirement(name="bearerAuth"))
 public ShareResponse share(@PathVariable UUID postId,@Valid@RequestBody ShareRequest request,@RequestHeader("Idempotency-Key")@NotBlank String key,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){
  return ShareResponse.from(commands.share(postId,auth.getName(),request.channel(),key,correlation));}
 @GetMapping("/posts/{postId}/summary")@Operation(summary="Read post interaction counters")
 public InteractionSummary summary(@PathVariable UUID postId,Authentication auth){return queries.summary(postId,auth==null?null:auth.getName());}
 @PostMapping("/posts/summaries")@Operation(summary="Read viewer-aware post interaction counters in batch",security=@SecurityRequirement(name="bearerAuth"))
 public List<InteractionSummary> summaries(@Valid@RequestBody PostSummariesRequest request,Authentication auth){return queries.summaries(request.postIds(),auth.getName());}
/**
  * Le total des « j'aime » RECUS par un compte (P4).
  *
  * <p><strong>Ce qu'elle remplace a l'ecran.</strong> Le profil affichait
  * « Abonnements · Abonnes · Publications ». Un nombre de publications ne dit
  * rien de ce qu'un compte apporte ; les j'aime recus, si.</p>
  *
  * <p><strong>La visibilite.</strong> Chacun lit son propre total sans condition.
  * Pour le total de QUELQU'UN D'AUTRE, la meme regle que le reste du profil
  * s'applique : un compte bloque -- dans un sens comme dans l'autre -- ne lit
  * rien, et la reponse vaut zero. Le filtre d'abonnement d'un profil prive est
  * applique par user-service, qui garde la relation ; ici on ferme ce qu'on peut
  * fermer sans dupliquer sa table.</p>
  *
  * <p>La reponse ne porte qu'un identifiant et un nombre : ni liste de
  * publications, ni liste de personnes.</p>
  */
 /**
  * Le total des j'aime recus par le compte CONNECTE (P4).
  *
  * <p>Separee de la route par identifiant, et c'est volontaire : l'application
  * n'a pas a deviner quel identifiant content-service connait comme auteur. Le
  * jeton le dit, c'est la seule source qui ne peut pas se tromper.</p>
  */
 @GetMapping("/me/likes-received")
 @Operation(summary="Total likes received on my published posts",security=@SecurityRequirement(name="bearerAuth"))
 public LikesReceivedResponse myLikesReceived(Authentication auth){
  String me=auth==null?null:auth.getName();
  return new LikesReceivedResponse(me,likesReceivedService.likesReceivedBy(me));
 }

 @GetMapping("/users/{userId}/likes-received")
 @Operation(summary="Total likes received on this account's published posts",security=@SecurityRequirement(name="bearerAuth"))
 public LikesReceivedResponse likesReceived(@PathVariable String userId,Authentication auth){
  String viewer=auth==null?null:auth.getName();
  if(viewer!=null&&!viewer.equals(userId)&&hiddenAuthors.hiddenFor(viewer).contains(userId)){
   return new LikesReceivedResponse(userId,0L);
  }
  return new LikesReceivedResponse(userId,likesReceivedService.likesReceivedBy(userId));
 }

 /** Un identifiant et un nombre, rien d'autre. */
 public record LikesReceivedResponse(String userId,long likesReceived){}

 @GetMapping("/me/likes")@Operation(summary="List posts liked by the authenticated user",security=@SecurityRequirement(name="bearerAuth"))
 public List<LikedPostResponse> likes(@RequestParam(defaultValue="50")@Min(1)@Max(100)int limit,Authentication auth){return queries.likes(auth.getName(),limit).stream().map(LikedPostResponse::from).toList();}
 /**
  * Les commentaires actifs d'une publication.
  *
  * <p>T2-A 2.2 : ceux des comptes bloques -- dans un sens comme dans l'autre --
  * n'y figurent plus. Ils restaient lisibles, avec « Profil indisponible » pour
  * seule difference, alors que le blocage ferme deja l'abonnement, le profil, le
  * fil et la messagerie.</p>
  *
  * <p>Un seul appel pour toute la liste, et aucun pour un visiteur anonyme, qui
  * n'a pas de blocage.</p>
  */
 @GetMapping("/posts/{postId}/comments")@Operation(summary="Read active comments")
 public List<CommentResponse> comments(@PathVariable UUID postId,@RequestParam(defaultValue="50")@Min(1)@Max(100)int limit,Authentication auth){
  String viewer=auth==null?null:auth.getName();
  var hidden=hiddenAuthors.hiddenFor(viewer);
  return queries.comments(postId,limit).stream()
    .filter(comment->comment.getAuthorId()==null||!hidden.contains(comment.getAuthorId()))
    .map(comment->CommentResponse.from(comment,commentLikes.status(comment.getId(),viewer))).toList();}
 @PutMapping("/comments/{id}/like")@Operation(summary="Like a comment",security=@SecurityRequirement(name="bearerAuth"))
 public CommentLikeResponse likeComment(@PathVariable UUID id,Authentication auth){return CommentLikeResponse.from(commentLikes.like(id,auth.getName()));}
 @DeleteMapping("/comments/{id}/like")@Operation(summary="Remove a comment like",security=@SecurityRequirement(name="bearerAuth"))
 public CommentLikeResponse unlikeComment(@PathVariable UUID id,Authentication auth){return CommentLikeResponse.from(commentLikes.unlike(id,auth.getName()));}
 @GetMapping("/comments/{id}/likes")
 public CommentLikeResponse commentLikeStatus(@PathVariable UUID id,Authentication auth){return CommentLikeResponse.from(commentLikes.status(id,auth==null?null:auth.getName()));}
 
 // ─── REVIEWS ─────────────────────────────────────────────────────────────────
 
 @PostMapping("/places/{placeId}/reviews")
 @ResponseStatus(HttpStatus.CREATED)
 @Operation(summary="Create a review for a place",security=@SecurityRequirement(name="bearerAuth"))
 public com.yeyamo_mobile.api.interaction_service.interfaces.rest.ReviewResponse createReview(
  @PathVariable UUID placeId,
  @Valid@RequestBody com.yeyamo_mobile.api.interaction_service.interfaces.rest.ReviewRequest request,
  @RequestHeader("Idempotency-Key")@NotBlank String key,
  @RequestHeader(value="X-Correlation-Id",required=false)String correlation,
  Authentication auth){
  var review=verifiedReviews.create(ReviewTargetType.PLACE,placeId,auth.getName(),request.rating().shortValue(),request.comment(),key,correlation);
  return com.yeyamo_mobile.api.interaction_service.interfaces.rest.ReviewResponse.from(review);
 }
 
 @PutMapping("/reviews/{id}")
 @Operation(summary="Update your review",security=@SecurityRequirement(name="bearerAuth"))
 public com.yeyamo_mobile.api.interaction_service.interfaces.rest.ReviewResponse updateReview(
  @PathVariable UUID id,
  @Valid@RequestBody com.yeyamo_mobile.api.interaction_service.interfaces.rest.ReviewRequest request,
  @RequestHeader("Idempotency-Key")@NotBlank String key,
  @RequestHeader(value="X-Correlation-Id",required=false)String correlation,
  Authentication auth){
  var review=verifiedReviews.update(id,auth.getName(),request.rating().shortValue(),request.comment(),key,correlation);
  return com.yeyamo_mobile.api.interaction_service.interfaces.rest.ReviewResponse.from(review);
 }
 
 @DeleteMapping("/reviews/{id}")
 @ResponseStatus(HttpStatus.NO_CONTENT)
 @Operation(summary="Delete a review (author or moderator only)",security=@SecurityRequirement(name="bearerAuth"))
 public void deleteReview(
  @PathVariable UUID id,
  @RequestHeader("Idempotency-Key")@NotBlank String key,
  @RequestHeader(value="X-Correlation-Id",required=false)String correlation,
  Authentication auth){
  verifiedReviews.delete(id,auth.getName(),key,correlation);
 }
 
 @GetMapping("/places/{placeId}/reviews")
 @Operation(summary="Get reviews for a place")
 public List<com.yeyamo_mobile.api.interaction_service.interfaces.rest.ReviewResponse> placeReviews(
  @PathVariable UUID placeId,
  @RequestParam(defaultValue="50")@Min(1)@Max(100)int limit){
  return verifiedReviews.publicReviews(ReviewTargetType.PLACE,placeId,org.springframework.data.domain.PageRequest.of(0,limit)).getContent().stream()
   .map(com.yeyamo_mobile.api.interaction_service.interfaces.rest.ReviewResponse::from).toList();
 }
 
 @GetMapping("/users/{userId}/reviews")
 @Operation(summary="Get reviews by a user")
 public List<com.yeyamo_mobile.api.interaction_service.interfaces.rest.ReviewResponse> userReviews(
  @PathVariable String userId,
  @RequestParam(defaultValue="50")@Min(1)@Max(100)int limit){
  return queries.reviewsByUser(userId,limit).stream()
   .map(com.yeyamo_mobile.api.interaction_service.interfaces.rest.ReviewResponse::from).toList();
 }
 
 private boolean admin(Authentication a){return a.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(v->v.equals("ROLE_ADMIN")||v.equals("ROLE_SUPER_ADMIN")||v.equals("ROLE_MODERATOR"));}
}
