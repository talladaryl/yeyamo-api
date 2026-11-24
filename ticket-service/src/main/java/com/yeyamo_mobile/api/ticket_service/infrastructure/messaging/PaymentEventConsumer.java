package com.yeyamo_mobile.api.ticket_service.infrastructure.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.ticket_service.application.InventoryService;
import com.yeyamo_mobile.api.ticket_service.application.TicketIssuanceService;
import com.yeyamo_mobile.api.ticket_service.domain.model.TicketOrderStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class PaymentEventConsumer {
    private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);

    private final ObjectMapper mapper;
    private final SpringTicketOrderRepository orders;
    private final SpringTicketHoldRepository holds;
    private final TicketIssuanceService issuance;
    private final InventoryService inventory;
    private final TicketProcessedEventRepository processed;
    private final OutboxService outbox;

    public PaymentEventConsumer(ObjectMapper mapper, SpringTicketOrderRepository orders,
            SpringTicketHoldRepository holds, TicketIssuanceService issuance,
            InventoryService inventory, TicketProcessedEventRepository processed,
            OutboxService outbox) {
        this.mapper = mapper;
        this.orders = orders;
        this.holds = holds;
        this.issuance = issuance;
        this.inventory = inventory;
        this.processed = processed;
        this.outbox = outbox;
    }

    @KafkaListener(
        topics = "${yeyamo.kafka.topics.payment-events:payment.events}",
        groupId = "${spring.kafka.consumer.group-id:ticket-service}"
    )
    @Transactional
    public void consume(String raw) throws Exception {
        JsonNode event = mapper.readTree(raw);
        UUID eventId = UUID.fromString(required(event, "eventId"));
        if (processed.existsById(eventId)) return;
        if (event.path("eventVersion").asInt() != 1) {
            throw new IllegalArgumentException("Unsupported payment event version");
        }
        String type = required(event, "eventType");
        JsonNode payload = event.path("payload");
        if (!"TICKET_ORDER".equals(payload.path("sourceType").asText())) {
            processed.save(new TicketProcessedEvent(eventId, type));
            return;
        }
        UUID orderId = UUID.fromString(required(payload, "sourceId"));
        switch (type) {
            case "payment.authorized", "payment.confirmed" ->
                confirm(orderId, payload.path("paymentId").asText(null));
            case "payment.failed" -> fail(orderId);
            default -> { }
        }
        processed.save(new TicketProcessedEvent(eventId, type));
    }

    private void confirm(UUID orderId, String paymentId) {
        TicketOrderEntity order = orders.findById(orderId).orElseThrow();
        if ("CONFIRMED".equals(order.getPaymentStatus())) return;
        TicketHoldEntity hold = holds.findByOrderId(orderId).orElseThrow();

        // Le paiement a reussi, mais la place n'est plus la : la commande a
        // expire et `OrderExpiryService` a rendu les places. Emettre un billet
        // ici le ferait sans place -- une survente. L'argent a ete pris, donc
        // le paiement est marque a rembourser et une alerte part en ERROR.
        // Remboursement manuel en V1, comme decide.
        if (!seatStillHeld(order, hold)) {
            refundRequired(order, hold, paymentId);
            return;
        }

        order.setPaymentStatus("CONFIRMED");
        order.setPaymentReference(paymentId);
        order.setStatus(TicketOrderStatus.PAID);
        order.setPaidAt(Instant.now());
        orders.save(order);
        inventory.confirmSale(hold.getTicketTypeId(), hold.getQuantity());
        issuance.issueTickets(orderId);
    }

    /**
     * La place de cette commande est-elle encore reservee pour elle ?
     *
     * <p>Deux signaux suffisent et ne dependent d'aucune lecture
     * supplementaire : la commande n'a pas ete close par le balayage, et la
     * reservation de place est encore {@code CONSUMED} —
     * {@code InventoryService.compensateFailedPayment} la passe a
     * {@code FAILED} en rendant les places.</p>
     */
    private boolean seatStillHeld(TicketOrderEntity order, TicketHoldEntity hold) {
        if (order.getStatus() == TicketOrderStatus.EXPIRED
                || order.getStatus() == TicketOrderStatus.CANCELLED) {
            return false;
        }
        return "CONSUMED".equals(hold.getStatus());
    }

    /**
     * Paiement encaisse, place perdue : rien n'est emis, tout est trace.
     *
     * <p>L'evenement {@code ticket.refund_required} porte le montant et la
     * reference du paiement, pour que payment-service passe le paiement en
     * {@code REFUND_REQUIRED} et qu'il apparaisse dans la console
     * d'administration. Aucun numero de telephone n'y figure.</p>
     */
    private void refundRequired(TicketOrderEntity order, TicketHoldEntity hold, String paymentId) {
        order.setPaymentStatus("REFUND_REQUIRED");
        orders.save(order);

        log.error("event=TICKET_PAYMENT_WITHOUT_SEAT orderId={} paymentId={} quantity={} "
                + "amount={} {} orderStatus={} holdStatus={} action=MANUAL_REFUND_REQUIRED",
                order.getId(), paymentId, hold.getQuantity(), order.getTotalAmount(),
                order.getCurrency(), order.getStatus(), hold.getStatus());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sourceType", "TICKET_ORDER");
        payload.put("sourceId", order.getId().toString());
        payload.put("paymentId", paymentId);
        payload.put("amount", order.getTotalAmount());
        payload.put("currency", order.getCurrency());
        payload.put("reason", "SEAT_NO_LONGER_AVAILABLE");
        outbox.publishRefundRequired(order.getId().toString(), payload);
    }

    private void fail(UUID orderId) {
        TicketOrderEntity order = orders.findById(orderId).orElseThrow();
        if ("FAILED".equals(order.getPaymentStatus())) return;
        order.setPaymentStatus("FAILED");
        order.setStatus(TicketOrderStatus.CANCELLED);
        order.setCancelledAt(Instant.now());
        orders.save(order);
        inventory.compensateFailedPayment(orderId);
    }

    private String required(JsonNode node, String field) {
        String value = node.path(field).asText();
        if (value.isBlank()) throw new IllegalArgumentException(field + " is required");
        return value;
    }
}
