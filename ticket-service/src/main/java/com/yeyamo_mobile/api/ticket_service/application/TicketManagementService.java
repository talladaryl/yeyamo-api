package com.yeyamo_mobile.api.ticket_service.application;
import com.yeyamo_mobile.api.ticket_service.domain.model.*;import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.*;import org.springframework.stereotype.*;import org.springframework.transaction.annotation.*;import java.math.*;import java.time.*;import java.util.*;
@Service public class TicketManagementService{
 private final SpringTicketSaleConfigurationRepository configs;private final SpringTicketTypeRepository types;private final SpringEventStaffAssignmentRepository staff;
 private final EventDetailsClient eventDetails;private final SpringTicketRepository tickets;
/** Constructeur de compatibilite : sans client ni depot de billets, les regles qui en
  * dependent ne sont pas appliquees. Utilise par les tests unitaires. */
 public TicketManagementService(SpringTicketSaleConfigurationRepository c,SpringTicketTypeRepository t,
   SpringEventStaffAssignmentRepository s){this(c,t,s,null,null);}
 @org.springframework.beans.factory.annotation.Autowired
 public TicketManagementService(SpringTicketSaleConfigurationRepository c,SpringTicketTypeRepository t,
   SpringEventStaffAssignmentRepository s,
   @org.springframework.beans.factory.annotation.Autowired(required=false) EventDetailsClient eventDetails,
   @org.springframework.beans.factory.annotation.Autowired(required=false) SpringTicketRepository tickets){
  configs=c;types=t;staff=s;this.eventDetails=eventDetails;this.tickets=tickets;}
 public record SaleConfig(String eventId,String partnerId,Instant salesStartAt,Instant salesEndAt,int maxTicketsPerBuyer,String currency){}
 public record TypeConfig(String code,String name,String description,BigDecimal price,int quantity,Instant salesStartAt,Instant salesEndAt,String accessZone,String gateInstructions){}
 @Transactional public TicketSaleConfigurationEntity configure(SaleConfig r){if(!r.salesStartAt().isBefore(r.salesEndAt())||r.maxTicketsPerBuyer()<1)throw new IllegalArgumentException("Invalid sales configuration");TicketSaleConfigurationEntity c=configs.findByEventId(r.eventId()).orElseGet(TicketSaleConfigurationEntity::new);if(c.getId()!=null&&!c.getPartnerId().equals(r.partnerId()))throw new SecurityException("Partner mismatch");c.setEventId(r.eventId());c.setPartnerId(r.partnerId());c.setSalesStartAt(r.salesStartAt());c.setSalesEndAt(r.salesEndAt());c.setMaxTicketsPerBuyer(r.maxTicketsPerBuyer());c.setCurrency(resolveCurrency(r.eventId(),r.currency()));c.setStatus("ACTIVE");return configs.save(c);}
 @Transactional public TicketTypeEntity type(UUID configId,String partner,TypeConfig r){TicketSaleConfigurationEntity c=configs.findById(configId).orElseThrow();if(!c.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");if(r.quantity()<1)throw new IllegalArgumentException("Invalid ticket type");validatePrice(r.price());TicketTypeEntity t=new TicketTypeEntity();t.setSaleConfigurationId(configId);t.setCode(r.code().toUpperCase(Locale.ROOT));t.setName(r.name());t.setDescription(r.description());t.setPrice(r.price());t.setQuantityTotal(r.quantity());t.setQuantityReserved(0);t.setQuantitySold(0);Instant[] period=resolvedPeriod(c.getEventId(),r.salesStartAt(),r.salesEndAt());t.setSalesStartAt(period[0]);t.setSalesEndAt(period[1]);t.setAccessZone(r.accessZone());t.setGateInstructions(r.gateInstructions());t.setStatus("ACTIVE");requireCapacityFits(c,null,r.quantity());return types.save(t);}
 @Transactional public EventStaffAssignmentEntity assign(String event,String partner,String user,StaffRole role,Instant from,Instant until){if(!from.isBefore(until))throw new IllegalArgumentException("Invalid validity period");EventStaffAssignmentEntity a=staff.findByEventIdAndUserId(event,user).orElseGet(EventStaffAssignmentEntity::new);if(a.getId()!=null&&!a.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");a.setEventId(event);a.setPartnerId(partner);a.setUserId(user);a.setRole(role);a.setStatus("ACTIVE");a.setValidFrom(from);a.setValidUntil(until);return staff.save(a);}
 @Transactional public void revokeStaff(UUID id,String partner){EventStaffAssignmentEntity a=staff.findById(id).orElseThrow();if(!a.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");a.setStatus("REVOKED");staff.save(a);}
 @Transactional public EventStaffAssignmentEntity changeStaffRole(UUID id,String event,String partner,StaffRole role){EventStaffAssignmentEntity a=staff.findById(id).orElseThrow();if(!a.getPartnerId().equals(partner)||!a.getEventId().equals(event))throw new SecurityException("Partner or event mismatch");a.setRole(role);return staff.save(a);}
 @Transactional(readOnly=true)public List<TicketTypeEntity>types(UUID config){return types.findBySaleConfigurationId(config);}@Transactional(readOnly=true)public List<EventStaffAssignmentEntity>staff(String event){return staff.findByEventIdOrderByCreatedAtDesc(event);}
 @Transactional(readOnly=true)public List<TicketTypeEntity>typesForPartnerEvent(String event,String partner){TicketSaleConfigurationEntity c=configs.findByEventId(event).orElseThrow();if(!c.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");return types.findBySaleConfigurationId(c.getId());}
 @Transactional(readOnly=true)public List<EventStaffAssignmentEntity>staffForPartnerEvent(String event,String partner){return staff.findByEventIdOrderByCreatedAtDesc(event).stream().filter(a->a.getPartnerId().equals(partner)).toList();}
 @Transactional(readOnly=true)public TicketSaleConfigurationEntity configurationForEvent(String event){return configs.findByEventId(event).orElseThrow();}

 /**
  * La billetterie d'un evenement, ou rien (C3 M5).
  *
  * <p>C'est la cause du 500 sur {@code GET /api/v1/tickets/events/{id}/types} :
  * {@link #configurationForEvent} fait {@code .orElseThrow()}, ce qui leve un
  * {@code NoSuchElementException} qu'aucun gestionnaire ne rattrape. Or un
  * evenement SANS billetterie est le cas NORMAL -- toute sortie creee par un
  * explorateur en est une -- et la page de l'evenement interroge cette route a
  * chaque ouverture. Un evenement sans billets n'est pas une erreur ; il n'a
  * simplement rien a vendre.</p>
  *
  * <p>{@link #configurationForEvent} est conservee telle quelle : les chemins
  * d'ecriture du partenaire ont besoin qu'une configuration absente soit une
  * erreur, et leur comportement ne change pas.</p>
  */
 @Transactional(readOnly=true)public java.util.Optional<TicketSaleConfigurationEntity> findConfigurationForEvent(String event){return configs.findByEventId(event);}

 @Transactional(readOnly=true)public List<TicketTypeEntity>availableTypes(String event){
  TicketSaleConfigurationEntity c=findConfigurationForEvent(event).orElse(null);
  if(c==null)return List.of();
  Instant now=Instant.now();
  // Les bornes de vente peuvent etre nulles : une fenetre non renseignee est une
  // fenetre OUVERTE, et non une exception. `now.isBefore(null)` levait un NPE,
  // donc un 500 de plus sur la meme route.
  if(!"ACTIVE".equals(c.getStatus()))return List.of();
  if(c.getSalesStartAt()!=null&&now.isBefore(c.getSalesStartAt()))return List.of();
  if(c.getSalesEndAt()!=null&&now.isAfter(c.getSalesEndAt()))return List.of();
  return types.findActiveTypesByConfiguration(c.getId()).stream().filter(t->(t.getSalesStartAt()==null||!now.isBefore(t.getSalesStartAt()))&&(t.getSalesEndAt()==null||!now.isAfter(t.getSalesEndAt()))&&t.getAvailableQuantity()>0).toList();}

 /**
  * Un billet est gratuit (prix nul) ou coute au moins le minimum de l'agregateur.
  * Entre les deux, aucun paiement mobile n'aboutirait.
  */
 void validatePrice(BigDecimal price){
  if(price==null||price.signum()<0)throw new IllegalArgumentException("Invalid ticket price");
  if(price.signum()>0&&price.compareTo(FeeSchedule.MINIMUM_PAID_PRICE)<0)
   throw new TicketPriceTooLowException(FeeSchedule.MINIMUM_PAID_PRICE);
 }

 /** Levee pour un prix compris entre 1 et 99 FCFA. */
 public static class TicketPriceTooLowException extends RuntimeException{
  private final BigDecimal minimum;
  TicketPriceTooLowException(BigDecimal minimum){
   super("Un billet payant coute au moins "+minimum.toPlainString()+" FCFA");
   this.minimum=minimum;
  }
  public BigDecimal getMinimum(){return minimum;}
 }

 // ------------------------------------------------- P4b : regles de billetterie

 /**
  * Cree la configuration de vente au premier type de billet, si elle n'existe pas.
  * Le partenaire et la devise viennent d'event-service, jamais du client.
  */
 @Transactional public TicketSaleConfigurationEntity configurationFor(String eventId,String partner){
  TicketSaleConfigurationEntity existing=configs.findByEventId(eventId).orElse(null);
  if(existing!=null){
   if(!existing.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");
   return existing;
  }
  if(eventDetails==null)throw new EventDetailsClient.DependencyUnavailableException();
  EventDetailsClient.EventDetails details=eventDetails.require(eventId);
  if(details.partnerId()==null||!details.partnerId().equals(partner))
   throw new SecurityException("Partner mismatch");
  Instant start=Instant.now();
  Instant end=details.startAt()==null?start.plusSeconds(86400):details.startAt();
  return configure(new SaleConfig(eventId,partner,start,end,10,
    CurrencyByCountry.of(details.countryCode())==null?CurrencyByCountry.CENTRAL
      :CurrencyByCountry.of(details.countryCode())));
 }

 /** La devise du pays de l'evenement prime sur celle que le client propose. */
 private String resolveCurrency(String eventId,String requested){
  String fromCountry=eventDetails==null?null
    :eventDetails.find(eventId).map(d->CurrencyByCountry.of(d.countryCode())).orElse(null);
  if(fromCountry!=null)return fromCountry;
  return requested==null||requested.isBlank()?CurrencyByCountry.CENTRAL
    :requested.toUpperCase(Locale.ROOT);
 }

 /**
  * Periode de vente : de maintenant au debut de l'evenement par defaut. Une periode
  * qui se termine apres le debut de l'evenement n'a pas de sens : on ne vend pas un
  * billet pour un concert deja commence.
  */
 private Instant[] resolvedPeriod(String eventId,Instant start,Instant end){
  Instant eventStart=eventDetails==null?null
    :eventDetails.find(eventId).map(EventDetailsClient.EventDetails::startAt).orElse(null);
  Instant from=start==null?Instant.now():start;
  Instant to=end!=null?end:eventStart!=null?eventStart:from.plusSeconds(86400);
  if(!from.isBefore(to))throw new TicketSalesPeriodInvalidException("La vente doit se terminer apres son debut");
  if(eventStart!=null&&to.isAfter(eventStart))
   throw new TicketSalesPeriodInvalidException("La vente ne peut pas se terminer apres le debut de l'evenement");
  return new Instant[]{from,to};
 }

 /**
  * La somme des quantites des types ne depasse pas la capacite de l'evenement, quand
  * elle est definie. {@code excluded} est le type en cours de modification.
  */
 private void requireCapacityFits(TicketSaleConfigurationEntity c,UUID excluded,int quantity){
  if(eventDetails==null)return;
  Integer capacity=eventDetails.require(c.getEventId()).capacity();
  if(capacity==null)return;
  int others=types.findBySaleConfigurationId(c.getId()).stream()
    .filter(t->excluded==null||!t.getId().equals(excluded))
    .mapToInt(TicketTypeEntity::getQuantityTotal).sum();
  if(others+quantity>capacity)throw new TicketCapacityExceededException(capacity,others+quantity);
 }

 /** Modifie un type. La quantite ne descend jamais sous les billets deja emis. */
 @Transactional public TicketTypeEntity updateType(UUID typeId,String partner,TypeConfig r){
  TicketTypeEntity t=types.findById(typeId).orElseThrow();
  TicketSaleConfigurationEntity c=configs.findById(t.getSaleConfigurationId()).orElseThrow();
  if(!c.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");
  validatePrice(r.price());
  if(r.quantity()<1)throw new IllegalArgumentException("Invalid ticket type");
  long issued=tickets==null?0:tickets.countIssuedForType(typeId);
  if(r.quantity()<issued)throw new TicketQuantityBelowSoldException(issued);
  requireCapacityFits(c,typeId,r.quantity());
  Instant[] period=resolvedPeriod(c.getEventId(),r.salesStartAt(),r.salesEndAt());
  t.setName(r.name());t.setDescription(r.description());t.setPrice(r.price());
  t.setQuantityTotal(r.quantity());t.setSalesStartAt(period[0]);t.setSalesEndAt(period[1]);
  t.setAccessZone(r.accessZone());t.setGateInstructions(r.gateInstructions());
  return types.save(t);
 }

 /** Arrete les ventes d'un type sans toucher aux billets deja emis. */
 @Transactional public TicketTypeEntity setTypeActive(UUID typeId,String partner,boolean active){
  TicketTypeEntity t=types.findById(typeId).orElseThrow();
  TicketSaleConfigurationEntity c=configs.findById(t.getSaleConfigurationId()).orElseThrow();
  if(!c.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");
  t.setStatus(active?"ACTIVE":"INACTIVE");
  return types.save(t);
 }

 /** Supprime un type, interdit des qu'il a vendu : la desactivation reste la voie. */
 @Transactional public void deleteType(UUID typeId,String partner){
  TicketTypeEntity t=types.findById(typeId).orElseThrow();
  TicketSaleConfigurationEntity c=configs.findById(t.getSaleConfigurationId()).orElseThrow();
  if(!c.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");
  long issued=tickets==null?0:tickets.countIssuedForType(typeId);
  if(issued>0)throw new TicketTypeHasSalesException(issued);
  types.delete(t);
 }

 /** Levee quand la somme des quantites depasse la capacite de l'evenement. */
 public static class TicketCapacityExceededException extends RuntimeException{
  private final int capacity;private final int requested;
  TicketCapacityExceededException(int capacity,int requested){
   super("Le total des billets ("+requested+") depasse la capacite ("+capacity+")");
   this.capacity=capacity;this.requested=requested;}
  public int getCapacity(){return capacity;}
  public int getRequested(){return requested;}
 }

 /** Levee pour une periode de vente incoherente. */
 public static class TicketSalesPeriodInvalidException extends RuntimeException{
  TicketSalesPeriodInvalidException(String message){super(message);}
 }

 /** Levee quand on tente de supprimer un type qui a deja vendu. */
 public static class TicketTypeHasSalesException extends RuntimeException{
  private final long issued;
  TicketTypeHasSalesException(long issued){
   super("Ce type de billet a "+issued+" billet(s) emis : desactivez-le plutot que de le supprimer");
   this.issued=issued;}
  public long getIssued(){return issued;}
 }

 /** Levee quand la quantite d'un type descendrait sous les billets emis. */
 public static class TicketQuantityBelowSoldException extends RuntimeException{
  private final long issued;
  TicketQuantityBelowSoldException(long issued){
   super("La quantite ne peut pas etre inferieure aux "+issued+" billet(s) deja emis");
   this.issued=issued;}
  public long getIssued(){return issued;}
 }
}
