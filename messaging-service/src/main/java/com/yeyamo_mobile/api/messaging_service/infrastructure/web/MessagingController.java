package com.yeyamo_mobile.api.messaging_service.infrastructure.web;
import static com.yeyamo_mobile.api.messaging_service.application.MessagingDtos.*;import java.time.Instant;import java.util.*;import org.springframework.http.HttpStatus;import org.springframework.security.core.Authentication;import org.springframework.web.bind.annotation.*;import com.yeyamo_mobile.api.messaging_service.application.MessagingApplicationService;import com.yeyamo_mobile.api.messaging_service.domain.*;import jakarta.validation.Valid;import jakarta.validation.constraints.*;
@RestController @RequestMapping("/api/v1/messaging")public class MessagingController{
 private final MessagingApplicationService service;private final com.yeyamo_mobile.api.messaging_service.application.OutingGroupAccessService outingGroups;public MessagingController(MessagingApplicationService service,com.yeyamo_mobile.api.messaging_service.application.OutingGroupAccessService outingGroups){this.service=service;this.outingGroups=outingGroups;}
 @PostMapping("/conversations")@ResponseStatus(HttpStatus.CREATED)public ConversationView create(@Valid@RequestBody CreateConversationRequest request,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return service.create(auth.getName(),new CreateConversation(request.type(),request.title(),request.participantIds()),correlation);}
 @PostMapping("/conversations/partner/{partnerId}")@ResponseStatus(HttpStatus.CREATED)public ConversationView createPartnerConversation(@PathVariable UUID partnerId,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return service.createPartnerConversation(auth.getName(),partnerId,correlation);}
 @PostMapping("/conversations/artisan/{artisanId}")public ConversationView createArtisanConversation(@PathVariable UUID artisanId,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return service.createArtisanConversation(auth.getName(),artisanId,correlation);}
 @GetMapping("/conversations")public List<ConversationSummary>list(Authentication auth){return service.list(auth.getName());}
 @GetMapping("/conversations/page")public org.springframework.data.domain.Page<ConversationSummary>page(Authentication auth,org.springframework.data.domain.Pageable pageable){return service.page(auth.getName(),pageable);}
 @GetMapping("/conversations/{id}")public ConversationView get(@PathVariable UUID id,Authentication auth){return service.get(auth.getName(),id);}
 @GetMapping("/outings/{outingId}/group")public ConversationView outingGroup(@PathVariable UUID outingId,Authentication auth){return outingGroups.resolveForMember(auth.getName(),outingId);}
 @PostMapping("/conversations/{id}/members")public ConversationView add(@PathVariable UUID id,@Valid@RequestBody MemberRequest request,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return service.addMember(auth.getName(),id,request.userId(),correlation);}
 @DeleteMapping("/conversations/{id}/members/{userId}")@ResponseStatus(HttpStatus.NO_CONTENT)public void remove(@PathVariable UUID id,@PathVariable String userId,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){service.removeMember(auth.getName(),id,userId,correlation);}
 /**
  * Bloque un compte DANS cette conversation (C6c G2) : il en sort et ne peut
  * plus y revenir ni y etre reajoute. PUT, parce que bloquer deux fois donne le
  * meme etat.
  */
 @PutMapping("/conversations/{id}/members/{userId}/block")@ResponseStatus(HttpStatus.NO_CONTENT)public void block(@PathVariable UUID id,@PathVariable String userId,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){service.blockMember(auth.getName(),id,userId,correlation);}
 @DeleteMapping("/conversations/{id}/members/{userId}/block")@ResponseStatus(HttpStatus.NO_CONTENT)public void unblock(@PathVariable UUID id,@PathVariable String userId,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){service.unblockMember(auth.getName(),id,userId,correlation);}
 @GetMapping("/conversations/{id}/blocks")public List<BlockedMemberView>blocks(@PathVariable UUID id,Authentication auth){return service.blockedMembers(auth.getName(),id);}
 /**
  * Retire la conversation de SA liste (C6 0.1), sans toucher aux autres membres.
  *
  * <p>Accepte meme apres un depart : quitter un groupe et le retirer de sa liste
  * sont deux gestes, et l'interface les enchaine sous « Quitter et supprimer ».</p>
  */
 @PostMapping("/conversations/{id}/clear")@ResponseStatus(HttpStatus.NO_CONTENT)public void clear(@PathVariable UUID id,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){service.clearForMe(auth.getName(),id,correlation);}
 @PostMapping("/conversations/{id}/leave")@ResponseStatus(HttpStatus.NO_CONTENT)public void leave(@PathVariable UUID id,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){service.leave(auth.getName(),id,correlation);}
 @PostMapping("/conversations/{id}/messages")@ResponseStatus(HttpStatus.CREATED)public MessageView send(@PathVariable UUID id,@Valid@RequestBody SendMessageRequest request,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return service.send(auth.getName(),id,new SendMessage(request.clientMessageId(),request.type(),request.body(),request.attachmentIds(),request.replyToMessageId()),correlation);}
 @GetMapping("/conversations/{id}/messages")public MessageSlice messages(@PathVariable UUID id,@RequestParam(required=false)Instant before,@RequestParam(required=false)UUID beforeId,@RequestParam(defaultValue="50")@Min(1)@Max(100)int limit,Authentication auth){return service.messages(auth.getName(),id,before,beforeId,limit);}
 @PatchMapping("/messages/{messageId}")public MessageView edit(@PathVariable UUID messageId,@Valid@RequestBody EditMessageRequest request,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return service.edit(auth.getName(),messageId,request.body(),correlation);}
 @DeleteMapping("/messages/{messageId}")@ResponseStatus(HttpStatus.NO_CONTENT)public void delete(@PathVariable UUID messageId,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){service.delete(auth.getName(),messageId,correlation);}
 /**
  * Qui peut ecrire dans ce groupe (C6c G3). Createur et administrateurs.
  *
  * <p>Un etat demande, et non une bascule : deux appareils qui envoient en meme
  * temps obtiennent le meme resultat.</p>
  */
 @PatchMapping("/conversations/{id}/send-policy")public ConversationView sendPolicy(@PathVariable UUID id,@Valid@RequestBody SendPolicyRequest request,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return service.setSendPolicy(auth.getName(),id,request.policy(),correlation);}
 /** Les messages epingles, pour le bandeau en haut de la conversation (C6c G4). */
 @GetMapping("/conversations/{id}/pins")public List<MessageView>pins(@PathVariable UUID id,Authentication auth){return service.pinnedMessages(auth.getName(),id);}
 /**
  * Epingle un message (C6c G4). Trois au plus : la quatrieme est refusee en 409,
  * sauf si l'appelant demande le remplacement du plus ancien apres confirmation.
  */
 @PutMapping("/messages/{messageId}/pin")public MessageView pin(@PathVariable UUID messageId,@RequestParam(defaultValue="false")boolean replaceOldest,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return service.pin(auth.getName(),messageId,replaceOldest,correlation);}
 @DeleteMapping("/messages/{messageId}/pin")public MessageView unpin(@PathVariable UUID messageId,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return service.unpin(auth.getName(),messageId,correlation);}
 /** Supprime un message POUR SOI (C6c G4) : toujours possible, sans delai. */
 @PostMapping("/messages/{messageId}/hide")@ResponseStatus(HttpStatus.NO_CONTENT)public void hide(@PathVariable UUID messageId,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){service.hideForMe(auth.getName(),messageId,correlation);}
 /** Transfere un message vers une ou plusieurs conversations (C6c G4). */
 @PostMapping("/messages/{messageId}/forward")@ResponseStatus(HttpStatus.CREATED)public List<MessageView>forward(@PathVariable UUID messageId,@Valid@RequestBody ForwardRequest request,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){return service.forward(auth.getName(),messageId,request.conversationIds(),correlation);}
 @PostMapping("/conversations/{id}/read/{messageId}")@ResponseStatus(HttpStatus.NO_CONTENT)public void read(@PathVariable UUID id,@PathVariable UUID messageId,@RequestHeader(value="X-Correlation-Id",required=false)String correlation,Authentication auth){service.read(auth.getName(),id,messageId,correlation);}
 public record CreateConversationRequest(@NotNull ConversationType type,@Size(max=120)String title,@NotEmpty@Size(max=100)Set<@NotBlank@Size(max=120)String>participantIds){}public record MemberRequest(@NotBlank@Size(max=120)String userId){}public record SendMessageRequest(@NotBlank@Size(max=120)String clientMessageId,@NotNull MessageType type,@Size(max=4000)String body,@Size(max=10)List<UUID>attachmentIds,UUID replyToMessageId){}public record EditMessageRequest(@NotBlank@Size(max=4000)String body){}public record SendPolicyRequest(@NotNull com.yeyamo_mobile.api.messaging_service.domain.SendPolicy policy){}public record ForwardRequest(@NotEmpty@Size(max=10)List<@NotNull UUID>conversationIds){}
}
