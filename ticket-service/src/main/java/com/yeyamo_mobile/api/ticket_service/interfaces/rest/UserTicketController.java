package com.yeyamo_mobile.api.ticket_service.interfaces.rest;

import com.yeyamo_mobile.api.ticket_service.application.*;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.*;
import com.yeyamo_mobile.api.ticket_service.partner.PartnerStatusGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tickets")
@Tag(name = "User Tickets", description = "User ticket operations")
@SecurityRequirement(name = "bearerAuth")
public class UserTicketController {
    
    private final InventoryService inventoryService;
    private final OrderService orderService;
    private final TicketIssuanceService ticketIssuanceService;
    private final TicketManagementService ticketManagement;
    private final PartnerStatusGuard partnerStatus;
    
    public UserTicketController(
            InventoryService inventoryService,
            OrderService orderService,
            TicketIssuanceService ticketIssuanceService,
            TicketManagementService ticketManagement,
            PartnerStatusGuard partnerStatus,
            com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketTypeRepository ticketTypes,
            EventDetailsClient eventDetails) {
        this.inventoryService = inventoryService;
        this.orderService = orderService;
        this.ticketIssuanceService = ticketIssuanceService;
        this.ticketManagement = ticketManagement;
        this.partnerStatus = partnerStatus;
        this.ticketTypes = ticketTypes;
        this.eventDetails = eventDetails;
    }

    /** Le nom, la date et la couverture de l'evenement, pour « Mes billets » (F3.1). */
    private final EventDetailsClient eventDetails;

    /** Lu seulement pour l'etiquette de categorie de « Mes billets » (T2-C 4.4). */
    private final com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketTypeRepository ticketTypes;
    
    @PostMapping("/hold")
    @Operation(summary = "Create ticket hold (reserve tickets)")
    public ResponseEntity<HoldResponse> createHold(
            @Valid @RequestBody CreateHoldRequest request,
            @RequestHeader("Idempotency-Key") @NotBlank String idempotencyKey,
            Authentication auth) {
        
        String userId = auth.getName();
        
        // Aucune nouvelle vente pour un partenaire suspendu, meme depuis une page deja ouverte.
        partnerStatus.requireSellable(ticketManagement.configurationForEvent(request.eventId()).getPartnerId());
        TicketHoldEntity hold = inventoryService.createHold(
            new InventoryService.CreateHoldRequest(
                userId,
                request.eventId(),
                request.ticketTypeId(),
                request.quantity(),
                idempotencyKey
            )
        );
        
        return ResponseEntity.ok(new HoldResponse(
            hold.getId(),
            hold.getQuantity(),
            hold.getExpiresAt(),
            hold.getStatus()
        ));
    }
    
    @DeleteMapping("/hold/{holdId}")
    @Operation(summary = "Release hold manually")
    public ResponseEntity<Void> releaseHold(@PathVariable UUID holdId) {
        inventoryService.releaseHold(holdId);
        return ResponseEntity.noContent().build();
    }
    
    @PostMapping("/orders")
    @Operation(summary = "Create order from hold")
    public ResponseEntity<OrderResponse> createOrder(
            @Valid @RequestBody CreateOrderRequest request,
            Authentication auth) {
        
        String userId = auth.getName();
        
        TicketOrderEntity order = orderService.createOrder(
            new OrderService.CreateOrderRequest(
                request.holdId(),
                userId,
                request.promotionCode(),
                request.operator(),
                request.phoneNumber(),
                countryClaim(auth)
            )
        );
        
        return ResponseEntity.ok(new OrderResponse(
            order.getId(),
            order.getReference(),
            order.getStatus(),
            order.getPaymentStatus(),
            order.getTotalAmount(),
            order.getCurrency(),
            order.getExpiresAt()
        ));
    }
    
    @GetMapping("/orders/{orderId}")
    @Operation(summary = "Get order details")
    public ResponseEntity<OrderResponse> getOrder(
            @PathVariable UUID orderId,
            Authentication auth) {
        
        TicketOrderEntity order = orderService.getUserOrders(auth.getName())
            .stream()
            .filter(o -> o.getId().equals(orderId))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Order not found"));
        
        return ResponseEntity.ok(new OrderResponse(
            order.getId(),
            order.getReference(),
            order.getStatus(),
            order.getPaymentStatus(),
            order.getTotalAmount(),
            order.getCurrency(),
            order.getExpiresAt()
        ));
    }
    
    @GetMapping("/my-orders")
    @Operation(summary = "Get user orders")
    public ResponseEntity<List<OrderResponse>> getMyOrders(Authentication auth) {
        List<TicketOrderEntity> orders = orderService.getUserOrders(auth.getName());
        
        List<OrderResponse> response = orders.stream()
            .map(o -> new OrderResponse(
                o.getId(),
                o.getReference(),
                o.getStatus(),
                o.getPaymentStatus(),
                o.getTotalAmount(),
                o.getCurrency(),
                o.getExpiresAt()
            ))
            .toList();
        
        return ResponseEntity.ok(response);
    }
    
    @GetMapping("/my-tickets")
    @Operation(summary = "Get user tickets")
    public ResponseEntity<List<TicketSummary>> getMyTickets(
            @RequestParam(required = false) com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus status,
            Authentication auth) {
        List<TicketEntity> tickets = ticketIssuanceService.getUserTickets(auth.getName(), status);
        java.util.Map<String, EventDetailsClient.EventDetails> events = eventsOf(tickets);

        List<TicketSummary> response = tickets.stream()
            .map(t -> {
                EventDetailsClient.EventDetails event = events.get(t.getEventId());
                return new TicketSummary(
                    t.getId(),
                    t.getSerialNumber(),
                    t.getEventId(),
                    t.getStatus(),
                    t.getIssuedAt(),
                    t.getUsedAt(),
                    categoryOf(t),
                    event == null ? null : event.title(),
                    event == null ? null : event.startAt(),
                    event == null ? null : event.coverMediaId()
                );
            })
            .toList();
        
        return ResponseEntity.ok(response);
    }

    /**
     * Les evenements des billets listes, lus UNE FOIS CHACUN (F3.1).
     *
     * <p><strong>Pourquoi les identifiants distincts.</strong> Une commande de
     * trois places donne trois billets du MEME evenement : resoudre par billet
     * ferait trois appels internes pour une seule reponse utile. La liste est
     * d'abord reduite a ses identifiants distincts -- c'est la meme lecon que la
     * projection unique des cartes de reservation.</p>
     *
     * <p>Un evenement introuvable, ou event-service indisponible, ne fait pas
     * echouer la liste : la carte retombe sur un libelle neutre, jamais sur
     * l'identifiant. Un billet reste affichable meme quand son evenement ne
     * repond pas.</p>
     */
    private java.util.Map<String, EventDetailsClient.EventDetails> eventsOf(List<TicketEntity> tickets) {
        java.util.Map<String, EventDetailsClient.EventDetails> resolved = new java.util.HashMap<>();
        tickets.stream()
                .map(TicketEntity::getEventId)
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .forEach(id -> eventDetails.find(id).ifPresent(details -> resolved.put(id, details)));
        return resolved;
    }

    @GetMapping("/{ticketId}")
    @Operation(summary = "Get owned ticket details")
    public ResponseEntity<TicketDetailResponse> getTicket(@PathVariable UUID ticketId, Authentication auth) {
        TicketEntity ticket = ticketIssuanceService.getUserTicket(ticketId, auth.getName());
        int[] seat = ticketIssuanceService.seatOf(ticket);
        EventDetailsClient.EventDetails event = eventDetails.find(ticket.getEventId()).orElse(null);
        return ResponseEntity.ok(new TicketDetailResponse(ticket.getId(), ticket.getOrderId(),
            ticket.getEventId(), ticket.getTicketTypeId(), ticket.getSerialNumber(), ticket.getStatus(),
            ticket.getIssuedAt(), ticket.getUsedAt(), ticket.getCancelledAt(), ticket.getRefundedAt(),
            ticket.getCreatedAt(),
            seat[0] == 0 ? null : seat[0], seat[1] == 0 ? null : seat[1],
            event == null ? null : event.title(),
            event == null ? null : event.startAt(),
            event == null ? null : event.coverMediaId()));
    }
    
    @GetMapping("/{ticketId}/qr")
    @Operation(summary = "Get ticket QR code")
    public ResponseEntity<TicketQrResponse> getTicketQr(
            @PathVariable UUID ticketId,
            Authentication auth) {
        
        TicketIssuanceService.TicketWithQr ticketWithQr = ticketIssuanceService
            .getTicketWithQr(ticketId, auth.getName());
        
        TicketEntity ticket = ticketWithQr.ticket();
        
        return ResponseEntity.ok(new TicketQrResponse(
            ticket.getId(),
            ticket.getSerialNumber(),
            ticket.getEventId(),
            ticket.getStatus(),
            ticketWithQr.qrToken()
        ));
    }
    
    // DTOs
    public record CreateHoldRequest(
        @NotBlank String eventId,
        @NotNull UUID ticketTypeId,
        @Min(1) int quantity
    ) {}
    
    public record HoldResponse(
        UUID holdId,
        int quantity,
        java.time.Instant expiresAt,
        String status
    ) {}
    
    /**
     * Une commande de billets.
     *
     * <p>{@code operator} et {@code phoneNumber} sont <strong>facultatifs</strong> :
     * un billet gratuit ne passe par aucun paiement, et l'application n'affiche alors
     * ni operateur ni numero. Leur forme reste verifiee quand ils sont presents ;
     * quand le total est payant et qu'ils manquent, {@code OrderService} refuse la
     * commande ({@code PAYMENT_OPERATOR_REQUIRED}, {@code PAYMENT_PHONE_REQUIRED}).
     * Les exiger ici rendait le billet gratuit <strong>inatteignable</strong> : la
     * requete etait rejetee par la validation avant d'atteindre le service, qui sait
     * pourtant traiter un total nul.</p>
     */
    public record CreateOrderRequest(
        @NotNull UUID holdId,
        String promotionCode,
        @Pattern(regexp = "mtn|orange|moov|airtel|mpesa|wave|free|tmoney|afrimoney") String operator,
        @Pattern(regexp = "\\+[1-9]\\d{1,14}") String phoneNumber
    ) {}

    private String countryClaim(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwt) {
            String country = jwt.getToken().getClaimAsString("country");
            if (country != null && !country.isBlank()) {
                return country;
            }
        }
        throw new TokenRefreshRequiredException();
    }
    
    public record OrderResponse(
        UUID orderId,
        String reference,
        com.yeyamo_mobile.api.ticket_service.domain.model.TicketOrderStatus status,
        String paymentStatus,
        java.math.BigDecimal totalAmount,
        String currency,
        java.time.Instant expiresAt
    ) {}
    
    public record TicketSummary(
        UUID ticketId,
        String serialNumber,
        String eventId,
        com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus status,
        java.time.Instant issuedAt,
        java.time.Instant usedAt,
        /**
         * La categorie du billet (T2-C 4.4). Ajout de champ OPTIONNEL, en fin de
         * record : aucun champ existant ne bouge.
         *
         * <p>« Mes billets » et l'ecran de controle doivent porter l'etiquette ;
         * sans ce champ, ils n'avaient que l'identifiant du type de billet, qui
         * ne dit rien a personne.</p>
         */
        String category,
        /**
         * Ce que la CARTE de « Mes billets » affiche (F3.1). Ajout en fin de
         * record, comme {@code category} : aucun champ existant ne bouge.
         *
         * <p>Le defaut ferme : la carte n'avait que {@code eventId}, et elle
         * l'affichait -- « Evenement : 9c4d1f08-... ». La date montree etait
         * celle de l'EMISSION, pas celle de la seance.</p>
         *
         * <p>Nuls quand event-service ne repond pas : la carte retombe alors sur
         * un libelle neutre, jamais sur l'identifiant.</p>
         */
        String eventTitle,
        java.time.Instant eventStartsAt,
        UUID eventCoverMediaId
    ) {}
    
    /**
     * La categorie d'un billet, lue sur son type (T2-C 4.4).
     *
     * <p>Un type introuvable -- il faudrait qu'il ait ete supprime apres
     * l'emission, ce que {@code deleteType} interdit des la premiere vente --
     * rend {@code STANDARD} plutot qu'une erreur : un billet doit rester
     * affichable.</p>
     */
    private String categoryOf(com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketEntity ticket) {
        return ticketTypes.findById(ticket.getTicketTypeId())
                .map(type -> type.category().name())
                .orElse(com.yeyamo_mobile.api.ticket_service.domain.model.TicketCategory.STANDARD.name());
    }

    public record TicketQrResponse(
        UUID ticketId,
        String serialNumber,
        String eventId,
        com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus status,
        String qrToken
    ) {}

    /**
     * Le detail d'un billet.
     *
     * <p>{@code seatIndex} et {@code orderSize} disent « Billet 2 sur 3 » (F3.2) :
     * une commande de trois places emet trois billets distincts, ce que l'ecran ne
     * disait pas. Les deux sont NULS quand la commande n'a qu'un billet, pour que
     * l'ecran n'affiche pas « Billet 1 sur 1 ».</p>
     *
     * <p>Les trois champs d'evenement suivent la meme raison que sur
     * {@code TicketSummary} : sans eux l'ecran n'avait que l'identifiant.</p>
     */
    public record TicketDetailResponse(UUID ticketId, UUID orderId, String eventId, UUID ticketTypeId,
        String serialNumber, com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus status,
        java.time.Instant issuedAt, java.time.Instant usedAt, java.time.Instant cancelledAt,
        java.time.Instant refundedAt, java.time.Instant createdAt,
        Integer seatIndex, Integer orderSize,
        String eventTitle, java.time.Instant eventStartsAt, UUID eventCoverMediaId) {}
}
