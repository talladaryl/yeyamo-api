package com.yeyamo_mobile.api.ticket_service.application;
import com.yeyamo_mobile.api.ticket_service.domain.model.*;
import com.yeyamo_mobile.api.ticket_service.domain.model.TicketCategory;import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.*;import org.springframework.stereotype.*;import org.springframework.transaction.annotation.*;import java.math.*;import java.time.*;import java.util.*;
@Service public class TicketManagementService{
 private final SpringTicketSaleConfigurationRepository configs;private final SpringTicketTypeRepository types;private final SpringEventStaffAssignmentRepository staff;
 private final EventDetailsClient eventDetails;private final SpringTicketRepository tickets;
 /**
  * CP 4.1. Faux en V1 : {@code yeyamo.payments.enabled} vaut {@code false}.
  *
  * <p>Meme source que {@link OrderService}, et meme raison : la V1 delivre des
  * billets GRATUITS et n'en vend aucun de payant. Le refus porte donc sur le
  * PRIX, pas sur la route -- poser {@code @RequiresPayments} sur la creation
  * d'un type fermerait la billetterie gratuite avec la payante, exactement le
  * contraire de la decision produit.</p>
  */
 private final boolean paymentsEnabled;
/** Constructeur de compatibilite : sans client ni depot de billets, les regles qui en
  * dependent ne sont pas appliquees. Utilise par les tests unitaires. */
 public TicketManagementService(SpringTicketSaleConfigurationRepository c,SpringTicketTypeRepository t,
   SpringEventStaffAssignmentRepository s){this(c,t,s,null,null);}
 /**
  * Forme sans le drapeau des paiements.
  *
  * <p>CP 4.1 : conservee pour que les tests existants compilent sans modification.
  * Elle choisit <strong>explicitement</strong> {@code paymentsEnabled = true}, pour
  * leur garder le sens qu'ils avaient : ils decrivent la creation de types payants,
  * et c'est bien cela qu'ils doivent continuer a verifier. Sans effet sur la
  * production : Spring n'appelle que le constructeur suivant.</p>
  */
 public TicketManagementService(SpringTicketSaleConfigurationRepository c,SpringTicketTypeRepository t,
   SpringEventStaffAssignmentRepository s,
   EventDetailsClient eventDetails,
   SpringTicketRepository tickets){
  this(c,t,s,eventDetails,tickets,true);}
 @org.springframework.beans.factory.annotation.Autowired
 public TicketManagementService(SpringTicketSaleConfigurationRepository c,SpringTicketTypeRepository t,
   SpringEventStaffAssignmentRepository s,
   @org.springframework.beans.factory.annotation.Autowired(required=false) EventDetailsClient eventDetails,
   @org.springframework.beans.factory.annotation.Autowired(required=false) SpringTicketRepository tickets,
   @org.springframework.beans.factory.annotation.Value("${yeyamo.payments.enabled:false}") boolean paymentsEnabled){
  configs=c;types=t;staff=s;this.eventDetails=eventDetails;this.tickets=tickets;this.paymentsEnabled=paymentsEnabled;}
 public record SaleConfig(String eventId,String partnerId,Instant salesStartAt,Instant salesEndAt,int maxTicketsPerBuyer,String currency){}
 /**
  * {@code category} ajoute en dernier par T2-C 4.2 : ajout OPTIONNEL, aucun
  * appel positionnel existant ne se decale. Nul, il est deduit du code par
  * {@code TicketCategory.resolve}, exactement comme la migration V7.
  */
 public record TypeConfig(String code,String name,String description,BigDecimal price,int quantity,Instant salesStartAt,Instant salesEndAt,String accessZone,String gateInstructions,TicketCategory category){
  public TypeConfig(String code,String name,String description,BigDecimal price,int quantity,Instant salesStartAt,Instant salesEndAt,String accessZone,String gateInstructions){
   this(code,name,description,price,quantity,salesStartAt,salesEndAt,accessZone,gateInstructions,null);
  }
  /** La categorie demandee, ou celle que le code designe. Jamais nulle. */
  public TicketCategory resolvedCategory(){return category!=null?category:TicketCategory.resolve(code);}
 }
 @Transactional public TicketSaleConfigurationEntity configure(SaleConfig r){if(!r.salesStartAt().isBefore(r.salesEndAt())||r.maxTicketsPerBuyer()<1)throw new IllegalArgumentException("Invalid sales configuration");TicketSaleConfigurationEntity c=configs.findByEventId(r.eventId()).orElseGet(TicketSaleConfigurationEntity::new);if(c.getId()!=null&&!c.getPartnerId().equals(r.partnerId()))throw new SecurityException("Partner mismatch");c.setEventId(r.eventId());c.setPartnerId(r.partnerId());c.setSalesStartAt(r.salesStartAt());c.setSalesEndAt(r.salesEndAt());c.setMaxTicketsPerBuyer(r.maxTicketsPerBuyer());c.setCurrency(resolveCurrency(r.eventId(),r.currency()));c.setStatus("ACTIVE");return configs.save(c);}
 @Transactional public TicketTypeEntity type(UUID configId,String partner,TypeConfig r){TicketSaleConfigurationEntity c=configs.findById(configId).orElseThrow();if(!c.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");if(r.quantity()<1)throw new IllegalArgumentException("Invalid ticket type");validatePrice(r.price());TicketTypeEntity t=new TicketTypeEntity();t.setSaleConfigurationId(configId);t.setCode(r.code().toUpperCase(Locale.ROOT));t.setName(r.name());t.setDescription(r.description());t.setPrice(r.price());t.setQuantityTotal(r.quantity());t.setQuantityReserved(0);t.setQuantitySold(0);Instant[] period=resolvedPeriod(c.getEventId(),r.salesStartAt(),r.salesEndAt());t.setSalesStartAt(period[0]);t.setSalesEndAt(period[1]);t.setAccessZone(r.accessZone());t.setGateInstructions(r.gateInstructions());t.setStatus("ACTIVE");
  t.setCategory(r.resolvedCategory());
  requireUniqueCategory(configId,r.resolvedCategory(),null);
  requireCapacityFits(c,null,r.quantity());return types.save(t);}

 /**
  * Une categorie au plus une fois par evenement (T2-C 4.2).
  *
  * <p>Un index UNIQUE la garantit en base ({@code V7}) ; ce refus-ci existe pour
  * que l'application recoive un code et un message au lieu d'une violation de
  * contrainte rendue 500. Les deux sont necessaires : la contrainte tient meme
  * si deux requetes arrivent en meme temps, le refus explique.</p>
  *
  * @param ignoredTypeId le type en cours de modification, exclu de la recherche
  */
 private void requireUniqueCategory(UUID configId,TicketCategory category,UUID ignoredTypeId){
  boolean taken=types.findBySaleConfigurationId(configId).stream()
   .filter(existing->ignoredTypeId==null||!ignoredTypeId.equals(existing.getId()))
   .anyMatch(existing->existing.category()==category);
  if(taken)throw new DuplicateTicketCategoryException(category);
 }

 /** Deux fois la meme categorie sur un evenement : refuse, 409. */
 public static class DuplicateTicketCategoryException extends RuntimeException{
  private final TicketCategory category;
  public DuplicateTicketCategoryException(TicketCategory category){
   super("Category already used for this event");this.category=category;
  }
  public TicketCategory getCategory(){return category;}
 }
 @Transactional public EventStaffAssignmentEntity assign(String event,String partner,String user,StaffRole role,Instant from,Instant until){if(!from.isBefore(until))throw new IllegalArgumentException("Invalid validity period");EventStaffAssignmentEntity a=staff.findByEventIdAndUserId(event,user).orElseGet(EventStaffAssignmentEntity::new);if(a.getId()!=null&&!a.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");a.setEventId(event);a.setPartnerId(partner);a.setUserId(user);a.setRole(role);a.setStatus("ACTIVE");a.setValidFrom(from);a.setValidUntil(until);return staff.save(a);}
 @Transactional public void revokeStaff(UUID id,String partner){EventStaffAssignmentEntity a=staff.findById(id).orElseThrow();if(!a.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");a.setStatus("REVOKED");staff.save(a);}
 @Transactional public EventStaffAssignmentEntity changeStaffRole(UUID id,String event,String partner,StaffRole role){EventStaffAssignmentEntity a=staff.findById(id).orElseThrow();if(!a.getPartnerId().equals(partner)||!a.getEventId().equals(event))throw new SecurityException("Partner or event mismatch");a.setRole(role);return staff.save(a);}
 @Transactional(readOnly=true)public List<TicketTypeEntity>types(UUID config){return types.findBySaleConfigurationId(config);}@Transactional(readOnly=true)public List<EventStaffAssignmentEntity>staff(String event){return staff.findByEventIdOrderByCreatedAtDesc(event);}
 /**
  * Les types de billets d'un evenement, vus par son partenaire (T2-C 1.1).
  *
  * <p><strong>Les deux causes de C3, sur cette meme ligne.</strong> Elle faisait
  * {@code configs.findByEventId(event).orElseThrow()} : un evenement qui n'a pas
  * encore de configuration de vente -- l'etat NORMAL juste apres sa creation, et
  * l'etat de tout evenement sans billetterie -- levait un
  * {@code NoSuchElementException} qu'aucun gestionnaire ne rattrapait, donc 500.
  * C'est exactement la sequence mesuree : evenement cree a 13:33:39, trois 500
  * entre 13:33 et 13:35, configuration apparue ensuite. Un evenement sans
  * billetterie n'a rien a vendre : la reponse est une liste vide.</p>
  *
  * <p>La seconde cause est le {@code SecurityException} de discordance de
  * partenaire, lui aussi non mappe : il devient 403, par le gestionnaire ajoute
  * dans {@code TicketBusinessExceptionHandler}, qui couvre du meme coup les
  * quinze autres emplacements du service.</p>
  *
  * <p>Le refus reste lu AVANT la liste : un partenaire qui n'est pas celui de
  * l'evenement obtient 403, jamais une liste vide qui lui laisserait croire que
  * l'evenement n'a pas de billets.</p>
  */
 @Transactional(readOnly=true)public List<TicketTypeEntity>typesForPartnerEvent(String event,String partner){
  TicketSaleConfigurationEntity c=configs.findByEventId(event).orElse(null);
  if(c==null)return List.of();
  if(!c.getPartnerId().equals(partner))throw new SecurityException("Partner mismatch");
  return types.findBySaleConfigurationId(c.getId());
 }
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
  * Pourquoi il n'y a rien a acheter, quand il n'y a rien a acheter (H2 1.2).
  *
  * <p><strong>Le defaut.</strong> {@link #availableTypes} rend une liste vide
  * dans QUATRE situations tres differentes, et l'ecran les confondait toutes en
  * « Aucun billet disponible » : un partenaire voyait ce message pour un billet
  * gratuit avec cinq cents places libres, simplement parce que la fenetre de
  * vente etait fermee. Une liste vide ne dit pas pourquoi elle est vide.</p>
  *
  * <p>Ces quatre etats sont calcules ici, pas dans l'application : la regle
  * appartient au serveur, et deux clients ne doivent pas pouvoir en tirer deux
  * conclusions differentes.</p>
  */
 public enum SalesState {
  /** Au moins un type est en vente, avec du stock. */
  ON_SALE,
  /** Des billets existent et leur vente est ouverte, mais tout est vendu. */
  SOLD_OUT,
  /** La vente est terminee. */
  SALES_CLOSED,
  /** La vente n'a pas encore commence. */
  SALES_NOT_OPEN,
  /** Aucun billet n'est propose pour cet evenement. */
  NO_TICKETS
 }

 /**
  * L'etat de la billetterie d'un evenement.
  *
  * <p>L'ordre des regles compte : un billet en vente l'emporte sur tout le
  * reste, et « epuise » ne se dit que d'une vente OUVERTE -- annoncer « epuise »
  * avant l'ouverture serait faux.</p>
  */
 @Transactional(readOnly=true)
 public SalesState salesState(String event){
  TicketSaleConfigurationEntity c=findConfigurationForEvent(event).orElse(null);
  if(c==null)return SalesState.NO_TICKETS;
  java.util.List<TicketTypeEntity> active=types.findActiveTypesByConfiguration(c.getId());
  if(active.isEmpty())return SalesState.NO_TICKETS;
  if(!"ACTIVE".equals(c.getStatus()))return SalesState.SALES_CLOSED;

  Instant now=Instant.now();
  boolean anyOnSale=false;
  boolean anyOpenWindow=false;
  boolean anyFutureWindow=false;
  for(TicketTypeEntity type:active){
   Instant from=firstNonNull(type.getSalesStartAt(),c.getSalesStartAt());
   Instant to=firstNonNull(type.getSalesEndAt(),c.getSalesEndAt());
   boolean notYet=from!=null&&now.isBefore(from);
   boolean over=to!=null&&now.isAfter(to);
   if(notYet){anyFutureWindow=true;continue;}
   if(over)continue;
   anyOpenWindow=true;
   if(type.getAvailableQuantity()>0)anyOnSale=true;
  }
  if(anyOnSale)return SalesState.ON_SALE;
  if(anyOpenWindow)return SalesState.SOLD_OUT;
  if(anyFutureWindow)return SalesState.SALES_NOT_OPEN;
  return SalesState.SALES_CLOSED;
 }

 private static Instant firstNonNull(Instant first,Instant second){return first!=null?first:second;}

 /**
  * Un billet est gratuit (prix nul) ou coute au moins le minimum de l'agregateur.
  * Entre les deux, aucun paiement mobile n'aboutirait.
  */
 void validatePrice(BigDecimal price){
  if(price==null||price.signum()<0)throw new IllegalArgumentException("Invalid ticket price");
  // CP 4.1. Un type de billet PAYANT ne se cree pas tant que la V1 n'encaisse
  // rien : il serait publie, puis refuse a la premiere reservation
  // (PAID_TICKETS_DISABLED), apres que le partenaire l'a annonce a son public.
  // Le refus arrive donc a la creation, avec son propre code.
  if(price.signum()>0&&!paymentsEnabled)throw new PaidTicketTypesUnavailableException();
  if(price.signum()>0&&price.compareTo(FeeSchedule.MINIMUM_PAID_PRICE)<0)
   throw new TicketPriceTooLowException(FeeSchedule.MINIMUM_PAID_PRICE);
 }

 /**
  * Levee a la creation ou a la modification d'un type de billet payant, tant que
  * les paiements sont fermes (CP 4.1).
  *
  * <p>Un billet gratuit, lui, se cree, se publie et se reserve normalement, avec
  * son QR existant : rien de ce chemin-la n'est touche.</p>
  */
 public static class PaidTicketTypesUnavailableException extends RuntimeException{
  PaidTicketTypesUnavailableException(){
   super("Les billets payants ne sont pas encore disponibles. Proposez un billet gratuit (prix 0).");
  }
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
  /*
   * H2 1.2. La fenetre par defaut court jusqu'a la FIN de l'evenement.
   *
   * Elle s'arretait au DEBUT (`details.startAt()`), ce qui fermait la vente au
   * moment ou le public arrive -- or on vend des billets a l'entree. Et comme
   * cette borne est un INSTANTANE, deplacer l'evenement ne la rouvrait pas : en
   * production, le concert du 29 decembre avait une vente fermee depuis le 23,
   * une heure apres la creation de sa configuration, et l'ecran disait « aucun
   * billet disponible » pour un billet gratuit avec 500 places libres.
   *
   * Repli a vingt-quatre heures seulement si l'evenement n'a ni fin ni debut --
   * impossible en base, les deux colonnes sont NOT NULL.
   */
  Instant end=details.endAt()!=null?details.endAt()
    :details.startAt()!=null?details.startAt():start.plusSeconds(86400);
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
  * Periode de vente : de maintenant a la FIN de l'evenement par defaut (H2 1.2).
  *
  * <p><strong>Ce qui etait faux.</strong> La borne par defaut etait le DEBUT de
  * l'evenement, et toute fin demandee apres ce debut etait refusee -- « on ne vend
  * pas un billet pour un concert deja commence ». C'est inexact : on vend des
  * billets a l'entree, pendant toute la soiree. Un partenaire qui voulait vendre
  * jusqu'a la fin se faisait refuser sa periode, et celui qui ne disait rien
  * voyait sa vente fermer a l'ouverture des portes.</p>
  *
  * <p><strong>La regle.</strong> La vente court jusqu'a la fin de l'evenement,
  * sauf si le partenaire a fixe une fin plus tot. Elle ne peut jamais depasser
  * la fin de l'evenement -- un billet vendu apres ne donne acces a rien -- ni se
  * terminer avant son propre debut.</p>
  */
 private Instant[] resolvedPeriod(String eventId,Instant start,Instant end){
  EventDetailsClient.EventDetails details=eventDetails==null?null:eventDetails.find(eventId).orElse(null);
  Instant eventStart=details==null?null:details.startAt();
  Instant eventEnd=details==null?null:details.endAt();
  // La borne haute est la fin de l'evenement ; a defaut son debut, a defaut
  // vingt-quatre heures. Les deux replis sont theoriques : les colonnes de
  // event-service sont NOT NULL.
  Instant ceiling=eventEnd!=null?eventEnd:eventStart;
  Instant from=start==null?Instant.now():start;
  Instant to=end!=null?end:ceiling!=null?ceiling:from.plusSeconds(86400);
  if(!from.isBefore(to))throw new TicketSalesPeriodInvalidException("La vente doit se terminer apres son debut");
  if(ceiling!=null&&to.isAfter(ceiling))
   throw new TicketSalesPeriodInvalidException("La vente ne peut pas se terminer apres la fin de l'evenement");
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
  // T2-C 4.2 : une categorie au plus une fois par evenement, a la modification
  // comme a la creation. Le type en cours est exclu de la recherche, sinon il se
  // refuserait lui-meme.
  requireUniqueCategory(c.getId(),r.resolvedCategory(),typeId);
  Instant[] period=resolvedPeriod(c.getEventId(),r.salesStartAt(),r.salesEndAt());
  t.setName(r.name());t.setDescription(r.description());t.setPrice(r.price());
  t.setCategory(r.resolvedCategory());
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
