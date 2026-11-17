package com.yeyamo_mobile.api.feed_service.interfaces.rest;import org.springframework.security.core.Authentication;import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;import org.springframework.web.bind.annotation.*;import com.yeyamo_mobile.api.feed_service.application.*;import io.swagger.v3.oas.annotations.*;import io.swagger.v3.oas.annotations.security.SecurityRequirement;import io.swagger.v3.oas.annotations.tags.Tag;import jakarta.validation.Valid;import jakarta.validation.constraints.*;import java.util.UUID;import org.springframework.http.HttpStatus;
import com.yeyamo_mobile.api.feed_service.interfaces.rest.dto.PostFeedbackRequest;
@RestController@RequestMapping("/api/v1/feed")@Tag(name="Personalized feed")public class FeedController{private final FeedQueryService service;private final FeedProjectionCommandService commands;public FeedController(FeedQueryService s,FeedProjectionCommandService c){service=s;commands=c;}@GetMapping@Operation(summary="Get ranked personalized feed",security=@SecurityRequirement(name="bearerAuth"))public FeedPage feed(@RequestParam(defaultValue="0")@Min(0)int page,@RequestParam(defaultValue="20")@Min(1)@Max(50)int size,@RequestParam(defaultValue="FOR_YOU")FeedAudience audience,@RequestHeader(value="X-Correlation-ID",required=false)String correlationId,Authentication auth){String bearer=auth instanceof JwtAuthenticationToken jwt?jwt.getToken().getTokenValue():null;return service.feed(auth.getName(),page,size,audience,bearer,correlationId);}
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
