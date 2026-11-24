package com.yeyamo_mobile.api.ticket_service.application;

import com.yeyamo_mobile.api.ticket_service.domain.model.TicketOrderStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
public class OrderService {
    
    private static final Logger logger = LoggerFactory.getLogger(OrderService.class);
    private static final Set<String> MOBILE_MONEY_OPERATORS = Set.of("mtn", "orange", "moov", "airtel", "mpesa", "wave", "free", "tmoney", "afrimoney");
    
    private final SpringTicketOrderRepository orderRepository;
    private final SpringTicketHoldRepository holdRepository;
    private final SpringTicketTypeRepository ticketTypeRepository;
    private final SpringTicketSaleConfigurationRepository configRepository;
    private final OutboxService outboxService;
    private final BigDecimal serviceFeePercent;
    private final SpringTicketRepository ticketRepository;
    private final InventoryService inventoryService;
    private final TicketIssuanceService issuanceService;

    /** Plafond de billets gratuits qu'un compte peut detenir pour un meme evenement. */
    static final int FREE_TICKETS_PER_EVENT = 10;
    
    public OrderService(
            SpringTicketOrderRepository orderRepository,
            SpringTicketHoldRepository holdRepository,
            SpringTicketTypeRepository ticketTypeRepository,
            SpringTicketSaleConfigurationRepository configRepository,
            OutboxService outboxService,
            SpringTicketRepository ticketRepository,
            InventoryService inventoryService,
            TicketIssuanceService issuanceService,
            @Value("${yeyamo.tickets.service-fee-percent:0}") BigDecimal serviceFeePercent) {
        this.ticketRepository = ticketRepository;
        this.inventoryService = inventoryService;
        this.issuanceService = issuanceService;
        this.orderRepository = orderRepository;
        this.holdRepository = holdRepository;
        this.ticketTypeRepository = ticketTypeRepository;
        this.configRepository = configRepository;
        this.outboxService = outboxService;
        this.serviceFeePercent = serviceFeePercent;
    }
    
    /**
     * Create order from hold
     * Idempotent operation
     */
    @Transactional
    public TicketOrderEntity createOrder(CreateOrderRequest request) {
        logger.info("Creating order for user: {} from hold: {}", request.userId(), request.holdId());
        
        // 1. Load hold
        TicketHoldEntity hold = holdRepository.findById(request.holdId())
            .orElseThrow(() -> new IllegalArgumentException("Hold not found: " + request.holdId()));
        
        // 2. Validate hold belongs to user
        if (!hold.getUserId().equals(request.userId())) {
            throw new SecurityException("Hold does not belong to user");
        }
        
        // 3. Check if order already exists for this hold (idempotency)
        if (hold.getOrderId() != null) {
            Optional<TicketOrderEntity> existing = orderRepository.findById(hold.getOrderId());
            if (existing.isPresent()) {
                logger.info("Order already exists for hold: {}", request.holdId());
                return existing.get();
            }
        }
        
        // 4. Validate hold status
        if (!"ACTIVE".equals(hold.getStatus())) {
            throw new IllegalStateException("Hold is not active: " + hold.getStatus());
        }
        
        if (hold.isExpired()) {
            throw new IllegalStateException("Hold has expired");
        }
        
        // 5. Load ticket type and config
        TicketTypeEntity ticketType = ticketTypeRepository
            .findById(hold.getTicketTypeId())
            .orElseThrow(() -> new IllegalStateException("Ticket type not found"));
        
        TicketSaleConfigurationEntity config = configRepository
            .findById(ticketType.getSaleConfigurationId())
            .orElseThrow(() -> new IllegalStateException("Sale configuration not found"));
        
        // 6. Calculate amounts
        BigDecimal subtotal = ticketType.getPrice()
            .multiply(BigDecimal.valueOf(hold.getQuantity()));
        
        BigDecimal discount = request.promotionCode() != null 
            ? calculateDiscount(subtotal, request.promotionCode())
            : BigDecimal.ZERO;
        
        BigDecimal serviceFee = subtotal
            .subtract(discount)
            .multiply(serviceFeePercent.divide(BigDecimal.valueOf(100)));
        
        BigDecimal total = subtotal
            .subtract(discount)
            .add(serviceFee);
        
        // Un billet gratuit ne passe par aucun paiement : ni operateur, ni numero,
        // ni pays, et aucune commande de paiement publiee.
        boolean free = total.signum() == 0;
        String operator = free ? null : validatedOperator(request.operator());
        String phoneNumber = free ? null : validatedPhoneNumber(request.phoneNumber());
        String paymentCountryCode = free ? null : validatedCountryCode(request.countryCode());
        if (free) {
            long held = ticketRepository.countFreeTicketsHeld(request.userId(), hold.getEventId());
            if (held + hold.getQuantity() > FREE_TICKETS_PER_EVENT) {
                throw new FreeTicketLimitReachedException(FREE_TICKETS_PER_EVENT);
            }
        }

        // 7. Create order
        TicketOrderEntity order = new TicketOrderEntity();
        order.setReference(generateOrderReference());
        order.setUserId(request.userId());
        order.setPartnerId(config.getPartnerId());
        order.setEventId(hold.getEventId());
        order.setStatus(TicketOrderStatus.CREATED);
        order.setPaymentStatus("PENDING");
        order.setSubtotal(subtotal);
        order.setDiscountAmount(discount);
        order.setServiceFee(serviceFee);
        order.setTotalAmount(total);
        order.setCurrency(config.getCurrency());
        order.setPromotionId(request.promotionCode());
        order.setExpiresAt(hold.getExpiresAt());
        order.setPaymentOperator(operator);
        order.setPaymentPhoneNumber(phoneNumber);
        order.setPaymentCountryCode(paymentCountryCode);
        
        order = orderRepository.save(order);
        
        // 8. Link hold to order
        hold.setOrderId(order.getId());
        hold.setStatus("CONSUMED");
        holdRepository.save(hold);
        
        // 9. Update order status
        order.setStatus(free ? TicketOrderStatus.PAID : TicketOrderStatus.AWAITING_PAYMENT);
        if (free) {
            order.setPaymentStatus("CONFIRMED");
        }
        orderRepository.save(order);
        outboxService.publishTicketOrderCreated(order.getId().toString(),
            order.getPartnerId(), order.getEventId(), ticketType.getId().toString(),
            hold.getQuantity(), order.getTotalAmount(), order.getCurrency());
        
        if (free) {
            // Place consommee et billets emis tout de suite, avec leur QR.
            inventoryService.confirmSale(ticketType.getId(), hold.getQuantity());
            issuanceService.issueTickets(order.getId());
            logger.info("event=FREE_TICKET_ORDER_ISSUED orderId={} eventId={} quantity={}",
                order.getId(), order.getEventId(), hold.getQuantity());
            return orderRepository.findById(order.getId()).orElse(order);
        }

        // 10. Publish payment request event (via outbox)
        outboxService.publishPaymentRequested(
            order.getId().toString(),
            order.getUserId(),
            order.getPartnerId(),
            order.getTotalAmount(),
            order.getCurrency(),
            order.getPaymentOperator(),
            order.getPaymentPhoneNumber(),
            order.getPaymentCountryCode(),
            Map.of(
                "orderId", order.getId().toString(),
                "eventId", order.getEventId(),
                "ticketTypeId", ticketType.getId().toString(),
                "quantity", hold.getQuantity()
            )
        );
        
        logger.info("Created order: {} (ref: {}) - Total: {} {}", 
            order.getId(), order.getReference(), order.getTotalAmount(), order.getCurrency());
        
        return order;
    }
    
    /**
     * Cancel order
     */
    @Transactional
    public void cancelOrder(UUID orderId, String reason) {
        TicketOrderEntity order = orderRepository.findById(orderId)
            .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        
        if (order.getStatus() == TicketOrderStatus.ISSUED) {
            throw new IllegalStateException("Cannot cancel issued order");
        }
        
        if (order.getStatus() == TicketOrderStatus.CANCELLED) {
            logger.warn("Order already cancelled: {}", orderId);
            return;
        }
        
        order.setStatus(TicketOrderStatus.CANCELLED);
        order.setCancelledAt(Instant.now());
        orderRepository.save(order);
        
        logger.info("Cancelled order: {} - Reason: {}", orderId, reason);
    }
    
    /**
     * Get order by reference
     */
    @Transactional(readOnly = true)
    public Optional<TicketOrderEntity> getOrderByReference(String reference) {
        return orderRepository.findByReference(reference);
    }
    
    /**
     * Get user orders
     */
    @Transactional(readOnly = true)
    public List<TicketOrderEntity> getUserOrders(String userId) {
        return orderRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }
    
    /**
     * Get event orders (for partner)
     */
    @Transactional(readOnly = true)
    public List<TicketOrderEntity> getEventOrders(String eventId) {
        return orderRepository.findByEventIdOrderByCreatedAtDesc(eventId);
    }
    
    private String generateOrderReference() {
        long timestamp = Instant.now().getEpochSecond();
        String random = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        return String.format("TKT-%d-%s", timestamp, random);
    }
    
    private BigDecimal calculateDiscount(BigDecimal subtotal, String promotionCode) {
        // TODO: Implement promotion code validation
        // For now, return zero discount
        return BigDecimal.ZERO;
    }

    private String validatedOperator(String operator) {
        if (operator == null || !MOBILE_MONEY_OPERATORS.contains(operator.trim().toLowerCase(Locale.ROOT))) {
            // Un refus nomme, pas une erreur serveur : depuis que le billet gratuit
            // existe, ces deux champs sont facultatifs dans la requete, et c'est ici
            // que le total payant les exige.
            throw new PaymentDetailsRequiredException("PAYMENT_OPERATOR_REQUIRED",
                    "Choisissez un operateur Mobile Money");
        }
        return operator.trim().toLowerCase(Locale.ROOT);
    }

    private String validatedPhoneNumber(String phoneNumber) {
        if (phoneNumber == null || !phoneNumber.matches("\\+[1-9]\\d{1,14}")) {
            throw new PaymentDetailsRequiredException("PAYMENT_PHONE_REQUIRED",
                    "Indiquez le numero Mobile Money au format international");
        }
        return phoneNumber;
    }

    /** Levee quand un billet payant est commande sans moyen de paiement. */
    public static class PaymentDetailsRequiredException extends RuntimeException {
        private final String code;

        PaymentDetailsRequiredException(String code, String message) {
            super(message);
            this.code = code;
        }

        public String getCode() {
            return code;
        }
    }

    private String validatedCountryCode(String countryCode) {
        if (countryCode == null || !countryCode.matches("[A-Z]{2}")) {
            throw new IllegalArgumentException("The account country is required for payment");
        }
        return countryCode;
    }
    
    // DTOs
    public record CreateOrderRequest(
        UUID holdId,
        String userId,
        String promotionCode,
        String operator,
        String phoneNumber,
        String countryCode
    ) {}

    /** Levee quand un compte depasse le plafond de billets gratuits pour un evenement. */
    public static class FreeTicketLimitReachedException extends RuntimeException {
        private final int limit;

        FreeTicketLimitReachedException(int limit) {
            super("Au maximum " + limit + " billets gratuits par evenement et par compte");
            this.limit = limit;
        }

        public int getLimit() {
            return limit;
        }
    }
}
