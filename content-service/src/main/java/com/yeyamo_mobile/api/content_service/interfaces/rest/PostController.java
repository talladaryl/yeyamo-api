package com.yeyamo_mobile.api.content_service.interfaces.rest;
import java.util.*;import org.springframework.http.*;import org.springframework.security.core.*;import org.springframework.web.bind.annotation.*;
import com.yeyamo_mobile.api.content_service.application.*;import com.yeyamo_mobile.api.content_service.domain.model.PostReferenceType;import io.swagger.v3.oas.annotations.*;import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;import io.swagger.v3.oas.annotations.tags.Tag;import jakarta.validation.Valid;import jakarta.validation.constraints.*;
@RestController @RequestMapping("/api/v1/posts") @Tag(name="Posts",description="Drafts and social publications")
public class PostController{
 private final PostApplicationService service;
 /** C5 K1.3. Un compte partenaire non valide ne cree rien. */
 private final com.yeyamo_mobile.api.content_service.partner.PartnerCreationGuard partnerCreation;
 /** T2-A : qui a le droit de lire le contenu de qui. La regle vit dans user-service. */
 private final com.yeyamo_mobile.api.content_service.infrastructure.client.UserServiceClient users;
 public PostController(PostApplicationService s,
   com.yeyamo_mobile.api.content_service.partner.PartnerCreationGuard partnerCreation,
   com.yeyamo_mobile.api.content_service.infrastructure.client.UserServiceClient users){
  service=s;this.partnerCreation=partnerCreation;this.users=users;}
 /**
  * Cree un brouillon.
  *
  * <p>{@code Idempotency-Key} est facultative mais recommandee : rejouer la meme cle
  * rend le brouillon deja cree, au lieu d'en creer un second. Meme contrat que
  * {@code POST /api/v1/stories}. Sans cle, le comportement d'avant R1 est conserve.</p>
  */
 @Operation(summary="Create a draft",security=@SecurityRequirement(name="bearerAuth"))
 @ApiResponse(responseCode="201",description="Draft created, or the draft already created with this Idempotency-Key")
 @PostMapping @ResponseStatus(HttpStatus.CREATED)
 public PostResponse create(@Valid @RequestBody PostRequest r,
   @RequestHeader(value="X-Correlation-Id",required=false)String correlation,
   @RequestHeader(value="Idempotency-Key",required=false)String idempotencyKey,
   Authentication auth){
  // C5 K1.3. Avant toute ecriture : un client n'est pas une barriere.
  partnerCreation.requireCreationAllowed(auth);
  return PostResponse.from(service.createDraft(auth.getName(),command(r),correlation,idempotencyKey));}
 @Operation(summary="Update a draft",security=@SecurityRequirement(name="bearerAuth"))@PutMapping("/{id}")
 public PostResponse update(@PathVariable UUID id,@Valid @RequestBody PostRequest r,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){
  return PostResponse.from(service.updateDraft(id,auth.getName(),admin(auth),command(r),correlation));}
 /**
  * Publie un brouillon, de facon idempotente (R1).
  *
  * <p>Republier une publication deja publiee rend 200 avec la publication telle
  * quelle, sans reemettre d'evenement. Un nouvel essai apres une reponse perdue n'a
  * donc pas a distinguer les deux cas.</p>
  */
 @Operation(summary="Publish a draft",security=@SecurityRequirement(name="bearerAuth"))
 @ApiResponse(responseCode="200",description="Published, or already published and returned unchanged")
 @PostMapping("/{id}/publish")
 public PostResponse publish(@PathVariable UUID id,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return PostResponse.from(service.publish(id,auth.getName(),admin(auth),correlation));}
 @Operation(summary="Change visibility",security=@SecurityRequirement(name="bearerAuth"))@PatchMapping("/{id}/visibility")
 public PostResponse visibility(@PathVariable UUID id,@Valid @RequestBody VisibilityRequest r,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){
  return PostResponse.from(service.changeVisibility(id,auth.getName(),admin(auth),r.visibility(),correlation));}
 @Operation(summary="Archive a publication",security=@SecurityRequirement(name="bearerAuth"))@PostMapping("/{id}/archive")
 public PostResponse archive(@PathVariable UUID id,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return PostResponse.from(service.archive(id,auth.getName(),admin(auth),correlation));}
 @Operation(summary="Take a publication out of the archives",security=@SecurityRequirement(name="bearerAuth"))
 @ApiResponse(responseCode="200",description="Published again, or already published and returned unchanged")
 @PostMapping("/{id}/unarchive")
 public PostResponse unarchive(@PathVariable UUID id,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return PostResponse.from(service.unarchive(id,auth.getName(),admin(auth),correlation));}
 /**
  * Epingle la publication sur le profil de son auteur (C6c P3).
  *
  * <p>PUT et non POST : epingler est idempotent, et le resultat de deux appels
  * identiques est le meme etat.</p>
  */
 @Operation(summary="Pin a publication to the author profile",security=@SecurityRequirement(name="bearerAuth"))
 @ApiResponse(responseCode="200",description="Pinned, or already pinned and returned unchanged")
 @ApiResponse(responseCode="403",description="POST_FORBIDDEN: the caller is not the author")
 @ApiResponse(responseCode="409",description="PIN_LIMIT_REACHED: three publications are already pinned")
 @PutMapping("/{id}/pin")
 public PostResponse pin(@PathVariable UUID id,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return PostResponse.from(service.pin(id,auth.getName(),admin(auth),correlation));}
 @Operation(summary="Remove the pin from a publication",security=@SecurityRequirement(name="bearerAuth"))
 @DeleteMapping("/{id}/pin")
 public PostResponse unpin(@PathVariable UUID id,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return PostResponse.from(service.unpin(id,auth.getName(),admin(auth),correlation));}
 /**
  * Ouvre ou ferme les commentaires (C6c X3). Auteur seulement.
  *
  * <p>Les commentaires deja ecrits restent lisibles : fermer n'efface rien.</p>
  */
 @Operation(summary="Open or close the comments of a publication",security=@SecurityRequirement(name="bearerAuth"))
 @ApiResponse(responseCode="200",description="The post, with commentsEnabled set")
 @ApiResponse(responseCode="403",description="POST_FORBIDDEN: the caller is not the author")
 @PatchMapping("/{id}/comments")
 public PostResponse comments(@PathVariable UUID id,@Valid @RequestBody CommentsSettingRequest r,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){
  return PostResponse.from(service.setCommentsEnabled(id,auth.getName(),admin(auth),Boolean.TRUE.equals(r.enabled()),correlation));}
 @Operation(summary="Edit the caption of an existing post",security=@SecurityRequirement(name="bearerAuth"))
 @ApiResponse(responseCode="200",description="The post, with editedAt set")
 @ApiResponse(responseCode="403",description="POST_FORBIDDEN: the caller is not the author")
 @ApiResponse(responseCode="404",description="POST_NOT_FOUND")
 @PatchMapping("/{id}")
 public PostResponse editCaption(@PathVariable UUID id,@Valid @RequestBody CaptionRequest r,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){
  return PostResponse.from(service.editCaption(id,auth.getName(),admin(auth),r.caption(),correlation));}
 @Operation(summary="Soft-delete a post",security=@SecurityRequirement(name="bearerAuth"))@DeleteMapping("/{id}")@ResponseStatus(HttpStatus.NO_CONTENT)
 public void delete(@PathVariable UUID id,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){service.delete(id,auth.getName(),admin(auth),correlation);}
 @Operation(summary="Get a public post")@GetMapping("/{id}")public PostResponse publicPost(@PathVariable UUID id){return PostResponse.from(service.publicPost(id));}
 @Operation(summary="Get public posts by ids")@GetMapping("/batch")public List<PostResponse> batch(@RequestParam List<UUID> ids){return service.publicPostsByIds(ids).stream().map(PostResponse::from).toList();}
 /**
  * Les publications publiees d'un auteur (T2-A, controle de la phase 1).
  *
  * <p><strong>La confidentialite est appliquee ICI, par le serveur.</strong>
  * Cette route rendait les publications de n'importe quel auteur a n'importe
  * quel compte connecte. Tant que user-service refusait l'en-tete d'un profil
  * prive d'un 403, l'ecran s'arretait avant d'y arriver ; depuis que cet
  * en-tete repond 200 -- nomme, contenu ferme --, l'application pourrait
  * demander ces publications, et c'est au serveur de les refuser.</p>
  *
  * <p>Une LISTE VIDE, et non un 403 : c'est la convention de cette route, qui
  * rend une liste, et l'ecran affiche deja « Ce compte est prive » a partir de
  * {@code contentVisible}. Un refus impossible a trancher rend lui aussi une
  * liste vide (H1.2) : le contenu n'est jamais rendu par defaut, mais la page de
  * profil, dont l'en-tete est nomme et complet, ne tombe plus en 503 pour
  * autant.</p>
  */
 @Operation(summary="List public posts by content author",security=@SecurityRequirement(name="bearerAuth"))@GetMapping("/authors/{authorId}")public List<PostResponse> publicByAuthor(@PathVariable String authorId,@RequestParam(defaultValue="50")@Min(1)@Max(100)int limit,Authentication auth){
  String viewer=auth==null?null:auth.getName();
  if(!users.canSeeAuthorContent(viewer,authorId))return List.of();
  return service.publicPostsByAuthor(authorId,limit).stream().map(PostResponse::from).toList();}
 /**
  * Le NOMBRE de publications publiques de cet auteur (G3 R55).
  *
  * <p><strong>Pourquoi cette route existe.</strong> L'ecran de profil public
  * comptait `publicPosts.data?.length` -- la longueur de la page deja chargee,
  * plafonnee a 50 par la route ci-dessus. Un compte de deux cents publications
  * affichait donc « 50 ». C'est le meme defaut que P4 avait constate sur son
  * propre profil, dans l'autre ecran : le compteur disait la page, pas le
  * total.</p>
  *
  * <p><strong>Les memes regles de visibilite, a la ligne pres.</strong> Un
  * compte ferme ou bloque rend ZERO, exactement comme la liste rend une liste
  * vide -- et pour la meme raison : « 0 publication » pour un compte qui en a
  * quarante serait une contre-verite, mais reveler le nombre d'un profil ferme
  * en serait une fuite. Zero est ce que l'ecran masque de toute facon, puisqu'il
  * n'affiche aucun compteur quand `contentVisible` est faux.</p>
  */
 @Operation(summary="Count public posts by content author",security=@SecurityRequirement(name="bearerAuth"))@GetMapping("/authors/{authorId}/count")public AuthorPostCountResponse publicCountByAuthor(@PathVariable String authorId,Authentication auth){
  String viewer=auth==null?null:auth.getName();
  if(!users.canSeeAuthorContent(viewer,authorId))return new AuthorPostCountResponse(authorId,0L);
  return new AuthorPostCountResponse(authorId,service.countPublicPostsByAuthor(authorId));}
 /** Un identifiant et un nombre, rien d'autre : aucune liste de personnes. */
 public record AuthorPostCountResponse(String authorId,long count){}
 @Operation(summary="List my posts",security=@SecurityRequirement(name="bearerAuth"))@GetMapping("/me")
 public List<PostResponse> mine(@RequestParam(defaultValue="50")@Min(1)@Max(100)int limit,Authentication auth){return service.myPosts(auth.getName(),limit).stream().map(PostResponse::from).toList();}
 @Operation(summary="Get one of my posts",security=@SecurityRequirement(name="bearerAuth"))@GetMapping("/me/{id}")
 public PostResponse mine(@PathVariable UUID id,Authentication auth){return PostResponse.from(service.myPost(id,auth.getName(),admin(auth)));}
 @Operation(summary="Find public posts by hashtag")@GetMapping("/hashtags/{tag}")
 public List<PostResponse> hashtag(@PathVariable String tag,@RequestParam(defaultValue="50")@Min(1)@Max(100)int limit){return service.byHashtag(tag,limit).stream().map(PostResponse::from).toList();}
 @Operation(summary="Find public posts linked to a catalog asset")@GetMapping("/catalog/{assetId}")
 public List<PostResponse> catalog(@PathVariable UUID assetId,@RequestParam(defaultValue="50")@Min(1)@Max(100)int limit){return service.byCatalogAsset(assetId,limit).stream().map(PostResponse::from).toList();}
 private PostCommand command(PostRequest r){PostReferenceType type=r.referenceType()!=null?r.referenceType():r.catalogAssetId()!=null?PostReferenceType.PLACE:PostReferenceType.NONE;String id=r.referenceId()!=null?r.referenceId():r.catalogAssetId()!=null?r.catalogAssetId().toString():null;return new PostCommand(r.caption(),r.visibility(),r.catalogAssetId(),r.mediaIds(),r.hashtags(),type,id,r.countryCode(),r.adminLevel1Id(),r.adminLevel2Id(),r.cityId(),r.localityId(),r.latitude(),r.longitude(),r.languageCode(),r.targetType(),r.targetId());}
 private boolean admin(Authentication a){return a.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(v->v.equals("ROLE_ADMIN")||v.equals("ROLE_SUPER_ADMIN")||v.equals("ROLE_MODERATOR"));}
}
