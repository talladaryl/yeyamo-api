package com.yeyamo_mobile.api.ticket_service.infrastructure.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

@Service
public class OutboxService {
    
    private static final Logger logger = LoggerFactory.getLogger(OutboxService.class);
    
    private final SpringOutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;
    
    public OutboxService(SpringOutboxRepository outboxRepository, ObjectMapper objectMapper) {
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }
    
    @Transactional
    public void publishTicketOrderCreated(String orderId, String partnerId,
            String eventId, String ticketTypeId, int quantity,
            BigDecimal amount, String currency) {
        publishEvent("TicketOrder", orderId, "ticket.order.created", Map.of(
            "orderId", orderId,
            "partnerId", partnerId,
            "eventId", eventId,
            "ticketTypeId", ticketTypeId,
            "quantity", quantity,
            "amount", amount,
            "currency", currency
        ));
    }

    @Transactional
    public void publishPaymentRequested(
            String orderId, 
            String userId, 
            String partnerId,
            BigDecimal amount, 
            String currency,
            String operator,
            String phoneNumber,
            String country,
            Map<String, Object> metadata) {
        
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sagaId", orderId);
        payload.put("sourceType", "TICKET_ORDER");
        payload.put("sourceId", orderId);
        payload.put("userId", userId);
        payload.put("partnerId", partnerId);
        payload.put("amount", amount);
        payload.put("currency", currency);
        payload.put("operator", operator);
        payload.put("phoneNumber", phoneNumber);
        payload.put("country", country);
        payload.put("idempotencyKey", "ticket:" + orderId + ":authorize");
        
        publishEvent("TicketOrder", orderId, "payment.authorization.requested", payload);
    }

    /**
     * Paiement encaisse mais place perdue : remboursement a faire (X7).
     *
     * <p>Emis par {@code PaymentEventConsumer} quand un paiement reussit apres
     * que {@code OrderExpiryService} a rendu les places. payment-service passe
     * alors le paiement en {@code REFUND_REQUIRED}. Le remboursement est
     * <strong>manuel en V1</strong> : cet evenement sert a le rendre visible,
     * pas a le declencher.</p>
     *
     * <p>La charge utile ne porte <strong>aucun numero de telephone</strong>.</p>
     */
    @Transactional
    public void publishRefundRequired(String orderId, Map<String, Object> payload) {
        publishEvent("TicketOrder", orderId, "ticket.refund_required", payload);
    }
    
    @Transactional
    /**
     * Les billets emis (F6.1).
     *
     * <p><strong>`userId` et `eventTitle` sont AJOUTES.</strong> Sans eux,
     * notification-service ne pouvait rien faire de cet evenement : son
     * `recipientFor` n'avait personne a qui adresser la notification, et le
     * modele n'avait pas de quoi nommer l'evenement. Obtenir un billet ne
     * produisait donc aucune notification, ni dans l'application ni par
     * courriel.</p>
     *
     * <p>`eventTitle` peut etre nul -- event-service peut ne pas repondre. Le
     * modele affiche alors un titre vide plutot que rien du tout ; c'est
     * preferable a l'absence totale de notification.</p>
     */
    public void publishTicketsIssued(
            String orderId,
            String partnerId,
            String eventId,
            List<String> ticketIds,
            BigDecimal amount,
            String currency,
            String userId,
            String eventTitle) {
        
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("orderId", orderId);
        payload.put("partnerId", partnerId);
        payload.put("eventId", eventId);
        payload.put("ticketIds", ticketIds);
        payload.put("quantity", ticketIds.size());
        payload.put("amount", amount);
        payload.put("currency", currency);
        payload.put("userId", userId);
        // `Map.of` refuse une valeur nulle : la charge utile est donc construite
        // dans une table qui l'accepte, et le titre absent n'est pas pose.
        if (eventTitle != null && !eventTitle.isBlank()) {
            payload.put("eventTitle", eventTitle);
        }
        
        publishEvent("TicketOrder", orderId, "ticket.issued", payload);
    }
    
    @Transactional
    public void publishTicketScanned(
            String ticketId, 
            String eventId, 
            String userId,
            String scannerUserId,
            String partnerId) {
        
        /*
         * G4 R76. `Map.of` refuse une valeur nulle : la charge utile est donc
         * construite dans une table qui l'accepte, et le partenaire absent
         * n'est simplement pas pose -- le consommateur retombe alors sur son
         * ancien comportement.
         */
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("ticketId", ticketId);
        payload.put("eventId", eventId);
        payload.put("staffId", hashIdentifier(scannerUserId));
        if (partnerId != null && !partnerId.isBlank()) {
            payload.put("partnerId", partnerId);
        }
        
        publishEvent("Ticket", ticketId, "ticket.validated", payload);
    }

    @Transactional
    public void publishScanRejected(String eventId, String scannerUserId,
            String result) {
        publishEvent("TicketEvent", eventId, "ticket.scan.rejected", Map.of(
            "eventId", eventId,
            "staffId", hashIdentifier(scannerUserId),
            "reason", result
        ));
    }
    
    @Transactional
    public void publishTicketCancelled(String ticketId, String userId, String reason) {
        Map<String, Object> payload = Map.of(
            "eventType", "TicketCancelled",
            "ticketId", ticketId,
            "userId", userId,
            "reason", reason
        );
        
        publishEvent("Ticket", ticketId, "TicketCancelled", payload);
    }
    
    /**
     * Un membre vient d'etre ajoute a l'equipe de controle d'un evenement (T2-C 6.1).
     *
     * <p><strong>Le defaut corrige.</strong> {@code StaffInvitationService.invite}
     * enregistrait l'affectation, journalisait {@code STAFF_INVITED}, et
     * n'emettait RIEN : aucun appel a cette classe, aucun evenement Kafka. Le
     * defaut etait donc en amont de notification-service -- il n'y avait pas
     * d'evenement a traiter, donc pas de modele manquant. Et quand bien meme :
     * notification-service ne consommait pas {@code ticket.events}, ce que T2-C
     * corrige aussi.</p>
     *
     * <p>{@code email} voyage dans la charge utile parce qu'il le faut : si le
     * compte n'a encore aucune ligne de preferences, notification-service n'a
     * aucune adresse ou envoyer, et {@code NotificationPreference.defaults} la
     * prend justement de la. C'est ce que font deja {@code place.suggestion.*} et
     * {@code partner.*}. Elle ne figure dans AUCUN journal : ce service ne
     * journalise que l'identifiant d'affectation, et {@code EmailChannelSender}
     * masque l'adresse.</p>
     */
    @Transactional
    public void publishStaffInvited(String assignmentId, String eventId, String userId, String email,
            String role, String eventTitle, Instant eventStartAt, Instant validFrom, Instant validUntil) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("assignmentId", assignmentId);
        payload.put("eventId", eventId);
        payload.put("userId", userId);
        if (email != null && !email.isBlank()) payload.put("email", email);
        payload.put("role", role);
        payload.put("eventTitle", eventTitle == null ? "" : eventTitle);
        payload.put("eventStartAt", eventStartAt);
        // La date ECRITE, a l'heure de Douala : un modele de notification ne sait
        // pas mettre en forme un instant, et « 2026-12-29T22:30:00Z » dans un
        // e-mail ne dit rien a personne. Africa/Douala est a UTC+1 toute l'annee.
        payload.put("eventDate", frenchDate(eventStartAt));
        payload.put("validFrom", validFrom);
        payload.put("validUntil", validUntil);
        publishEvent("EventStaffAssignment", assignmentId, "ticket.staff.invited", payload);
    }

    /**
     * L'invitation adressee a quelqu'un qui n'a pas encore de compte (T2-D 5.1).
     *
     * <p>Elle porte l'adresse, et doit la porter : il n'y a AUCUN compte a qui
     * resoudre une preference de notification, donc notification-service n'a
     * aucun autre moyen de savoir ou ecrire. C'est le meme chemin que
     * {@code ticket.staff.invited} pour un compte existant.</p>
     *
     * <p>Aucun identifiant de compte : il n'y en a pas. Et rien dans ce service
     * ne journalise l'adresse -- seul l'identifiant de l'invitation l'est.</p>
     */
    @Transactional
    public void publishStaffInvitationPending(String invitationId, String eventId, String email,
            String role, String eventTitle, Instant eventStartAt, Instant expiresAt) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("invitationId", invitationId);
        payload.put("eventId", eventId);
        if (email != null && !email.isBlank()) payload.put("email", email);
        payload.put("role", role);
        payload.put("eventTitle", eventTitle == null ? "" : eventTitle);
        payload.put("eventStartAt", eventStartAt);
        payload.put("eventDate", frenchDate(eventStartAt));
        payload.put("expiresAt", expiresAt);
        publishEvent("PendingStaffInvitation", invitationId, "ticket.staff.invitation_pending", payload);
    }

    /**
     * Le rappel J-2 d'un billet (T2-C 8.1).
     *
     * <p>La date et l'heure sont mises en forme ICI, a l'heure de Douala : un
     * modele de notification ne sait pas ecrire un instant. Le titulaire est
     * designe par son identifiant seul -- notification-service resout son adresse
     * depuis ses preferences, et aucune adresse ne transite par ce service.</p>
     */
    @Transactional
    public void publishTicketReminder(String ticketId, String eventId, String ownerUserId,
            String category, String eventTitle, Instant startAt, String locationName) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ticketId", ticketId);
        payload.put("eventId", eventId);
        payload.put("userId", ownerUserId);
        payload.put("category", category);
        payload.put("eventTitle", eventTitle == null ? "" : eventTitle);
        payload.put("eventDate", frenchDate(startAt));
        payload.put("eventTime", frenchTime(startAt));
        payload.put("locationName", locationName == null ? "" : locationName);
        publishEvent("Ticket", ticketId, "ticket.reminder.due", payload);
    }

    private static final java.time.format.DateTimeFormatter FRENCH_TIME =
            java.time.format.DateTimeFormatter.ofPattern("HH'h'mm", java.util.Locale.FRENCH);

    /** « 23h30 », a l'heure de Douala. */
    private static String frenchTime(Instant instant) {
        if (instant == null) return "";
        return FRENCH_TIME.format(instant.atZone(java.time.ZoneId.of("Africa/Douala")));
    }

    private static final java.time.format.DateTimeFormatter FRENCH_DATE =
            java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy 'à' HH'h'mm", java.util.Locale.FRENCH);

    /** « 29 decembre 2026 a 23h30 », a l'heure de Douala. */
    private static String frenchDate(Instant instant) {
        if (instant == null) return "";
        return FRENCH_DATE.format(instant.atZone(java.time.ZoneId.of("Africa/Douala")));
    }

    private void publishEvent(String aggregateType, String aggregateId, String eventType, Map<String, Object> payload) {
        try {
            UUID eventId = UUID.randomUUID();
            Instant occurredAt = Instant.now();
            Map<String,Object> envelope = new LinkedHashMap<>();
            envelope.put("eventId", eventId);
            envelope.put("eventType", eventType);
            envelope.put("eventVersion", 1);
            envelope.put("occurredAt", occurredAt);
            envelope.put("producer", "ticket-service");
            envelope.put("aggregateId", aggregateId);
            envelope.put("correlationId", eventId.toString());
            envelope.put("payload", payload);
            TicketOutboxEntity outbox = new TicketOutboxEntity();
            outbox.setId(eventId);
            outbox.setAggregateType(aggregateType);
            outbox.setAggregateId(aggregateId);
            outbox.setEventType(eventType);
            outbox.setPayload(objectMapper.writeValueAsString(envelope));
            outbox.setStatus("PENDING");
            
            outboxRepository.save(outbox);
            
            logger.debug("Published {} event to outbox for {}: {}", eventType, aggregateType, aggregateId);
            
        } catch (JsonProcessingException e) {
            logger.error("Failed to serialize event payload", e);
            throw new RuntimeException("Failed to publish event", e);
        }
    }

    private String hashIdentifier(String value) {
        if (value == null) return "anonymous";
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8))).substring(0, 16);
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
