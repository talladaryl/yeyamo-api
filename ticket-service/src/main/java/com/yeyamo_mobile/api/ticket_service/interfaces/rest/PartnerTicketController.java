package com.yeyamo_mobile.api.ticket_service.interfaces.rest;
import com.yeyamo_mobile.api.ticket_service.application.*;import com.yeyamo_mobile.api.ticket_service.partner.PartnerStatusGuard;import com.yeyamo_mobile.api.ticket_service.staff.StaffInvitationService;import com.yeyamo_mobile.api.ticket_service.domain.model.*;import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.*;import jakarta.validation.*;import jakarta.validation.constraints.*;import org.springframework.beans.factory.annotation.*;import org.springframework.http.*;import org.springframework.web.bind.annotation.*;import org.springframework.web.client.*;import java.math.*;import java.time.*;import java.util.*;
@RestController @RequestMapping("/api/v1/partners/{partnerId}/tickets")public class PartnerTicketController{
 private final TicketManagementService service;private final RestClient partners;private final PartnerStatusGuard partnerStatus;private final StaffInvitationService staffInvitations;public PartnerTicketController(TicketManagementService s,PartnerStatusGuard partnerStatus,StaffInvitationService staffInvitations,@Value("${yeyamo.services.partner-url:http://partner-service:8087}")String url){service=s;this.partnerStatus=partnerStatus;this.staffInvitations=staffInvitations;partners=RestClient.create(url);}
 public record SaleRequest(@NotBlank String eventId,@NotNull Instant salesStartAt,@NotNull Instant salesEndAt,@Min(1)int maxTicketsPerBuyer,@Pattern(regexp="[A-Z]{3}")String currency){}
 /**
  * {@code category} ajoute en dernier par T2-C 4.2 : champ OPTIONNEL. Absent, la
  * categorie est deduite du code, exactement comme la migration V7.
  */
 public record TypeRequest(@NotBlank String code,@NotBlank String name,String description,@NotNull@DecimalMin("0")BigDecimal price,@Min(1)int quantity,Instant salesStartAt,Instant salesEndAt,String accessZone,String gateInstructions,TicketCategory category){}
 public record StaffRequest(@NotBlank String eventId,@NotBlank String userId,@NotNull StaffRole role,@NotNull Instant validFrom,@NotNull Instant validUntil){}
 @PutMapping("/configuration")public TicketSaleConfigurationEntity config(@PathVariable String partnerId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth,@Valid@RequestBody SaleRequest r){allowWrite(partnerId,"partner:ticket-manage",auth);return service.configure(new TicketManagementService.SaleConfig(r.eventId(),partnerId,r.salesStartAt(),r.salesEndAt(),r.maxTicketsPerBuyer(),r.currency()));}
 @PostMapping("/configurations/{id}/types")public TicketTypeEntity type(@PathVariable String partnerId,@PathVariable UUID id,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth,@Valid@RequestBody TypeRequest r){allowWrite(partnerId,"partner:ticket-manage",auth);return service.type(id,partnerId,new TicketManagementService.TypeConfig(r.code(),r.name(),r.description(),r.price(),r.quantity(),r.salesStartAt(),r.salesEndAt(),r.accessZone(),r.gateInstructions(),r.category()));}
 /**
  * Ajoute un type de billet a un evenement, en creant la configuration de vente au
  * premier appel. Le partenaire et la devise viennent d'event-service, jamais du
  * client.
  */
 @PostMapping("/events/{eventId}/types")public TicketTypeEntity typeForEvent(@PathVariable String partnerId,@PathVariable String eventId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth,@Valid@RequestBody TypeRequest r){
  allowWrite(partnerId,"partner:ticket-manage",auth);
  TicketSaleConfigurationEntity configuration=service.configurationFor(eventId,partnerId);
  return service.type(configuration.getId(),partnerId,new TicketManagementService.TypeConfig(r.code(),r.name(),r.description(),r.price(),r.quantity(),r.salesStartAt(),r.salesEndAt(),r.accessZone(),r.gateInstructions(),r.category()));
 }
 /** Modifie un type. La quantite ne descend jamais sous les billets deja emis. */
 @PutMapping("/types/{typeId}")public TicketTypeEntity updateType(@PathVariable String partnerId,@PathVariable UUID typeId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth,@Valid@RequestBody TypeRequest r){
  allowWrite(partnerId,"partner:ticket-manage",auth);
  return service.updateType(typeId,partnerId,new TicketManagementService.TypeConfig(r.code(),r.name(),r.description(),r.price(),r.quantity(),r.salesStartAt(),r.salesEndAt(),r.accessZone(),r.gateInstructions(),r.category()));
 }
 public record TypeActiveRequest(boolean active){}
 /** Arrete ou reprend les ventes d'un type, sans toucher aux billets emis. */
 @PatchMapping("/types/{typeId}/active")public TicketTypeEntity typeActive(@PathVariable String partnerId,@PathVariable UUID typeId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth,@Valid@RequestBody TypeActiveRequest r){
  allowWrite(partnerId,"partner:ticket-manage",auth);
  return service.setTypeActive(typeId,partnerId,r.active());
 }
 /** Supprime un type, interdit des qu'il a vendu. */
 @DeleteMapping("/types/{typeId}")public void deleteType(@PathVariable String partnerId,@PathVariable UUID typeId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth){
  allowWrite(partnerId,"partner:ticket-manage",auth);
  service.deleteType(typeId,partnerId);
 }
 @GetMapping("/events/{eventId}/types")public List<TicketTypeEntity>types(@PathVariable String partnerId,@PathVariable String eventId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth){allow(partnerId,"partner:ticket-view",auth);return service.typesForPartnerEvent(eventId,partnerId);}
 @PostMapping("/staff")public EventStaffAssignmentEntity staff(@PathVariable String partnerId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth,@Valid@RequestBody StaffRequest r){allowWrite(partnerId,"partner:staff-manage",auth);staffInvitations.requirePartnerRole(r.role());return service.assign(r.eventId(),partnerId,r.userId(),r.role(),r.validFrom(),r.validUntil());}
 public record StaffByEmailRequest(@NotBlank @jakarta.validation.constraints.Email String email,String eventId){}
 /**
  * La reponse a une invitation d'equipe (T2-D 5.1).
  *
  * <p><strong>Elle est la MEME que le compte existe ou non.</strong>
  * {@code assignmentId} et {@code displayName} valaient l'identifiant de
  * l'affectation creee et le nom du compte trouve : leur seule presence disait a
  * l'organisateur qu'une adresse a un compte YeYamo. Ils sont desormais
  * TOUJOURS nuls -- la forme du record ne change pas, donc aucune application ne
  * casse, et le mobile n'en lisait de toute facon aucun des deux.</p>
  *
  * <p>{@code status} est un AJOUT en fin de record, et vaut {@code SENT} dans les
  * deux cas. {@code pendingInvitationId} n'est renseigne QUE pour les tests du
  * serveur -- il n'est jamais rendu a l'organisateur, voir
  * {@link #sent(String, StaffRole, UUID)}.</p>
  */
 public record StaffByEmailResponse(UUID assignmentId,String displayName,String eventId,StaffRole role,
   String status){
  /** « Invitation envoyee », sans rien qui distingue les deux chemins. */
  public static StaffByEmailResponse sent(String eventId,StaffRole role){
   return new StaffByEmailResponse(null,null,eventId,role,"SENT");
  }
  /**
   * La meme reponse, pour le chemin « compte absent ».
   *
   * <p>L'identifiant de l'invitation en attente n'est PAS porte par la reponse :
   * il n'y figure pas, et cette surcharge existe pour que l'appelant interne
   * puisse le tracer sans qu'il sorte. Le resultat est strictement identique a
   * {@link #sent(String, StaffRole)}.</p>
   */
  public static StaffByEmailResponse sent(String eventId,StaffRole role,UUID pendingInvitationId){
   return sent(eventId,role);
  }
 }
 /**
  * Ajoute un membre d'equipe par l'adresse e-mail de son compte YeYamo.
  *
  * <p>La reponse ne porte que le nom affiche : ni l'adresse, ni aucune autre donnee
  * du compte. L'adresse ne voyage que dans le corps de la requete interne, jamais
  * dans une URL ni dans un journal.</p>
  *
  * <p>Le partenaire ne peut attribuer que {@link StaffRole#ACCESS_CONTROLLER}, le
  * controle des billets. Les autres roles restent a l'administrateur.</p>
  */
 @PostMapping("/staff/by-email")public StaffByEmailResponse staffByEmail(@PathVariable String partnerId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth,@Valid@RequestBody StaffByEmailRequest r){
  allowWrite(partnerId,"partner:staff-manage",auth);
  return staffInvitations.invite(partnerId,r.email(),r.eventId());
 }
 /**
  * Invite un membre d'equipe par son « @identifiant » (H2 1.4).
  *
  * <p>Meme permission, meme role, meme fenetre et MEME forme de reponse que
  * {@code /staff/by-email} : l'etape « Equipe » du parcours de creation n'a ainsi
  * qu'un seul contrat a lire, quel que soit ce que l'organisateur a tape.</p>
  *
  * <p>La difference tient a l'erreur : un identifiant inconnu rend
  * {@code STAFF_HANDLE_NOT_FOUND}, alors qu'une adresse inconnue rend la reponse
  * ordinaire. Un @identifiant est public -- il est deja resolu par
  * {@code GET /users/handle/&#123;handle&#125;} -- donc le refus ne revele rien,
  * et l'organisateur doit savoir qu'il s'est trompe d'identifiant.</p>
  */
 @PostMapping("/staff/by-handle")public StaffByEmailResponse staffByHandle(@PathVariable String partnerId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth,@Valid@RequestBody StaffByHandleRequest r){
  allowWrite(partnerId,"partner:staff-manage",auth);
  return staffInvitations.inviteByHandle(partnerId,r.handle(),r.eventId());
 }
 /** Le « @ » de tete est tolere : l'organisateur le tape. */
 public record StaffByHandleRequest(@NotBlank @Size(max=64) String handle,@NotBlank String eventId){}
 public record StaffResponse(UUID id,String eventId,String partnerId,String userId,String displayName,String avatarUrl,StaffRole role,String status,Instant validFrom,Instant validUntil,Instant createdAt,Instant updatedAt){}
 /**
  * L'equipe d'un evenement, avec le NOM de chaque membre.
  *
  * <p>H2 : les noms sont resolus en UN appel, par {@code StaffInvitationService
  * .displayNames}. Avant, chaque membre declenchait un appel a
  * {@code /api/v1/users/{id}} avec {@code UUID.fromString} sur un identifiant de
  * compte numerique -- qui levait, etait avale, et laissait l'identifiant brut a
  * la place du nom.</p>
  */
 @GetMapping("/events/{eventId}/staff")public List<StaffResponse>staff(@PathVariable String partnerId,@PathVariable String eventId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth){
  allow(partnerId,"partner:staff-manage",auth);
  List<EventStaffAssignmentEntity>assignments=service.staffForPartnerEvent(eventId,partnerId);
  Map<String,String>names=staffInvitations.displayNames(assignments.stream().map(EventStaffAssignmentEntity::getUserId).toList());
  return assignments.stream().map(x->staffResponse(x,names)).toList();
 }
 public record StaffRoleRequest(@NotNull StaffRole role){}
 @PutMapping("/events/{eventId}/staff/{assignmentId}/role")public EventStaffAssignmentEntity staffRole(@PathVariable String partnerId,@PathVariable String eventId,@PathVariable UUID assignmentId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth,@Valid@RequestBody StaffRoleRequest r){allowWrite(partnerId,"partner:staff-manage",auth);staffInvitations.requirePartnerRole(r.role());return service.changeStaffRole(assignmentId,eventId,partnerId,r.role());}
 @DeleteMapping("/events/{eventId}/staff/{assignmentId}")public void revokeEventStaff(@PathVariable String partnerId,@PathVariable String eventId,@PathVariable UUID assignmentId,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth){allowWrite(partnerId,"partner:staff-manage",auth);service.revokeStaff(assignmentId,partnerId);}
 @DeleteMapping("/staff/{id}")public void revoke(@PathVariable String partnerId,@PathVariable UUID id,@RequestHeader(HttpHeaders.AUTHORIZATION)String auth){allowWrite(partnerId,"partner:staff-manage",auth);service.revokeStaff(id,partnerId);}
 /**
  * Une ligne d'equipe. Le nom vient de la table resolue en amont ; a defaut,
  * l'identifiant du compte -- qui reste une reponse, la ou un 500 n'en serait pas
  * une.
  *
  * <p>{@code avatarUrl} est nul : {@code /internal/users/display-names} ne porte
  * que le nom. Ce n'est pas une regression -- l'appel d'avant levait avant meme
  * d'avoir une reponse, donc l'avatar etait DEJA nul pour tout le monde -- et
  * aucun ecran de l'equipe n'en affiche : ils rendent une icone generique.</p>
  *
  * <p>Statique et visible dans le paquet : {@code StaffListShowsDisplayNameTest}
  * appelle CETTE methode, et non une copie. Le reste de la route passe par
  * {@code allow}, qui interroge partner-service et ne peut pas etre substitue
  * ici.</p>
  */
 static StaffResponse staffResponse(EventStaffAssignmentEntity x,Map<String,String>names){String name=names.getOrDefault(x.getUserId(),x.getUserId());return new StaffResponse(x.getId(),x.getEventId(),x.getPartnerId(),x.getUserId(),name,null,x.getRole(),x.getStatus(),x.getValidFrom(),x.getValidUntil(),x.getCreatedAt(),x.getUpdatedAt());}
 /**
  * La permission dit que cette personne peut agir pour ce partenaire ; le statut dit
  * que ce partenaire a encore le droit d'agir. Les deux sont exiges pour une ecriture.
  */
 private void allowWrite(String partner,String permission,String auth){allow(partner,permission,auth);partnerStatus.requireWritablePartner(partner);}
 private void allow(String partner,String permission,String auth){Map<?,?>r=partners.get().uri("/api/v1/partners/{p}/staff/permissions/{x}",partner,permission).header(HttpHeaders.AUTHORIZATION,auth).retrieve().body(Map.class);if(r==null||!Boolean.TRUE.equals(r.get("allowed")))throw new SecurityException("Partner permission denied");}}
