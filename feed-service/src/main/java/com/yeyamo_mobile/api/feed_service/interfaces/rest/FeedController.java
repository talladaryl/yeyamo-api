package com.yeyamo_mobile.api.feed_service.interfaces.rest;import org.springframework.security.core.Authentication;import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;import org.springframework.web.bind.annotation.*;import com.yeyamo_mobile.api.feed_service.application.*;import io.swagger.v3.oas.annotations.*;import io.swagger.v3.oas.annotations.security.SecurityRequirement;import io.swagger.v3.oas.annotations.tags.Tag;import jakarta.validation.Valid;import jakarta.validation.constraints.*;import java.util.UUID;import org.springframework.http.HttpStatus;
import com.yeyamo_mobile.api.feed_service.interfaces.rest.dto.PostFeedbackRequest;
@RestController@RequestMapping("/api/v1/feed")@Tag(name="Personalized feed")public class FeedController{private final FeedQueryService service;private final FeedProjectionCommandService commands;
 /**
  * T2-A 2.2. Les comptes bloques, dans les deux sens, n'apparaissent pas dans le fil.
  *
  * <p>H1.2 : par le resolveur et non plus par le client HTTP directement. Le
  * resolveur garde la derniere reponse connue et retombe sur les blocages
  * connus localement, pour que le fil ne soit plus jamais indisponible parce que
  * user-service ne repond pas.</p>
  */
 private final HiddenAuthorResolver hiddenAuthors;
 public FeedController(FeedQueryService s,FeedProjectionCommandService c,
   HiddenAuthorResolver hiddenAuthors){service=s;commands=c;this.hiddenAuthors=hiddenAuthors;}
 @GetMapping@Operation(summary="Get ranked personalized feed",security=@SecurityRequirement(name="bearerAuth"))public FeedPage feed(@RequestParam(defaultValue="0")@Min(0)int page,@RequestParam(defaultValue="20")@Min(1)@Max(50)int size,@RequestParam(defaultValue="FOR_YOU")FeedAudience audience,@RequestHeader(value="X-Correlation-ID",required=false)String correlationId,Authentication auth){String bearer=auth instanceof JwtAuthenticationToken jwt?jwt.getToken().getTokenValue():null;return withoutBlockedAuthors(auth.getName(),service.feed(auth.getName(),page,size,audience,bearer,correlationId));}
 /**
  * Retire du fil les publications des comptes bloques (T2-A 2.2).
  *
  * <p>Un blocage reel refusait l'abonnement, masquait l'identite de l'auteur et
  * fermait son profil -- mais ses publications restaient dans le fil, avec
  * « Profil indisponible » en en-tete et le contenu en dessous. Un blocage doit
  * tout fermer.</p>
  *
  * <p>Ici et non dans {@code FeedQueryService} : le fil est mis en cache par
  * spectateur et par page, et le blocage, lui, change a tout moment. Filtrer
  * APRES la lecture du cache garantit qu'un blocage pose il y a une seconde
  * s'applique a une page mise en cache il y a une minute.</p>
  *
  * <p>{@code hasNext} est conserve : la pagination porte sur la source, et
  * l'amputer ferait croire a la fin du fil.</p>
  */
 private FeedPage withoutBlockedAuthors(String viewer,FeedPage source){
  if(source.items().isEmpty())return source;
  var hidden=hiddenAuthors.hiddenFor(viewer);
  if(hidden.isEmpty())return source;
  var kept=source.items().stream().filter(item->item.authorId()==null||!hidden.contains(item.authorId())).toList();
  if(kept.size()==source.items().size())return source;
  return new FeedPage(source.userId(),source.page(),source.size(),source.hasNext(),kept,source.generatedAt());}
 /**
  * L'avis du porteur sur une publication.
  *
  * <p>204 : il n'y a rien a rendre, et le mobile a deja retire la carte.
  * Idempotent, le dernier avis gagne.</p>
  */
 @PutMapping("/posts/{postId}/feedback")
 @ResponseStatus(HttpStatus.NO_CONTENT)
 @Operation(summary="Record what the viewer thinks of one post",security=@SecurityRequirement(name="bearerAuth"))
 public void feedback(@PathVariable UUID postId,@Valid @RequestBody PostFeedbackRequest request,Authentication auth){
  commands.feedback(auth.getName(),postId,request.signal());}}
