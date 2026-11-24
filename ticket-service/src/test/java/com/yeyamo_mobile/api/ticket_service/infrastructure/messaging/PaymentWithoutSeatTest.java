package com.yeyamo_mobile.api.ticket_service.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.ticket_service.application.InventoryService;
import com.yeyamo_mobile.api.ticket_service.application.TicketIssuanceService;
import com.yeyamo_mobile.api.ticket_service.domain.model.TicketOrderStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketHoldRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketOrderRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketHoldEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketOrderEntity;

/**
 * Un paiement qui reussit apres la liberation des places.
 *
 * <p>C'est la contrepartie de {@code OrderExpiryService} : des que les places
 * reviennent au stock, un billet ne peut plus etre emis pour cette commande.
 * L'argent ayant ete pris, le paiement doit passer a rembourser — jamais
 * produire un billet sans place.</p>
 */
class PaymentWithoutSeatTest {

    private static final UUID ORDER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID TICKET_TYPE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private SpringTicketOrderRepository orders;
    private SpringTicketHoldRepository holds;
    private TicketIssuanceService issuance;
    private InventoryService inventory;
    private TicketProcessedEventRepository processed;
    private OutboxService outbox;
    private PaymentEventConsumer consumer;

    @BeforeEach
    void setup() {
        orders = mock(SpringTicketOrderRepository.class);
        holds = mock(SpringTicketHoldRepository.class);
        issuance = mock(TicketIssuanceService.class);
        inventory = mock(InventoryService.class);
        processed = mock(TicketProcessedEventRepository.class);
        outbox = mock(OutboxService.class);
        when(processed.existsById(any(UUID.class))).thenReturn(false);
        when(orders.save(any(TicketOrderEntity.class))).thenAnswer(call -> call.getArgument(0));
        consumer = new PaymentEventConsumer(new ObjectMapper(), orders, holds, issuance, inventory,
                processed, outbox);
    }

    private TicketOrderEntity order(TicketOrderStatus status) {
        TicketOrderEntity order = new TicketOrderEntity();
        order.setId(ORDER_ID);
        order.setStatus(status);
        order.setPaymentStatus("PENDING");
        order.setTotalAmount(new BigDecimal("15000"));
        order.setCurrency("XAF");
        return order;
    }

    private TicketHoldEntity hold(String status) {
        TicketHoldEntity hold = new TicketHoldEntity();
        hold.setId(UUID.randomUUID());
        hold.setOrderId(ORDER_ID);
        hold.setTicketTypeId(TICKET_TYPE_ID);
        hold.setQuantity(2);
        hold.setStatus(status);
        return hold;
    }

    private void authorized() throws Exception {
        consumer.consume("{\"eventId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"eventType\":\"payment.authorized\",\"eventVersion\":1,"
                + "\"payload\":{\"sourceType\":\"TICKET_ORDER\","
                + "\"sourceId\":\"" + ORDER_ID + "\",\"paymentId\":\"pay-1\"}}");
    }

    @Test
    void anExpiredOrderGetsNoTicketAndIsMarkedForRefund() throws Exception {
        TicketOrderEntity order = order(TicketOrderStatus.EXPIRED);
        when(orders.findById(ORDER_ID)).thenReturn(Optional.of(order));
        when(holds.findByOrderId(ORDER_ID)).thenReturn(Optional.of(hold("FAILED")));

        authorized();

        assertEquals("REFUND_REQUIRED", order.getPaymentStatus());
        // Aucun billet, et surtout aucune vente confirmee : `confirmSale`
        // leverait de toute facon, la place n'etant plus reservee.
        verify(issuance, never()).issueTickets(any(UUID.class));
        verify(inventory, never()).confirmSale(any(UUID.class), anyInt());
    }

    @Test
    void theRefundEventCarriesTheAmountAndNoPhoneNumber() throws Exception {
        TicketOrderEntity order = order(TicketOrderStatus.EXPIRED);
        when(orders.findById(ORDER_ID)).thenReturn(Optional.of(order));
        when(holds.findByOrderId(ORDER_ID)).thenReturn(Optional.of(hold("FAILED")));

        authorized();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).publishRefundRequired(eq(ORDER_ID.toString()), payload.capture());

        Map<String, Object> sent = payload.getValue();
        assertEquals("TICKET_ORDER", sent.get("sourceType"));
        assertEquals("pay-1", sent.get("paymentId"));
        assertEquals(new BigDecimal("15000"), sent.get("amount"));
        assertEquals("XAF", sent.get("currency"));
        assertEquals("SEAT_NO_LONGER_AVAILABLE", sent.get("reason"));
        // La journalisation et la charge utile ne doivent jamais porter de
        // numero de telephone : aucune cle n'y ressemble.
        assertEquals(false, sent.keySet().stream()
                .anyMatch(key -> key.toLowerCase().contains("phone")));
    }

    @Test
    void aReleasedHoldAloneIsEnoughToRefuseIssuing() throws Exception {
        // La commande n'a pas encore ete close par le balayage, mais la place
        // est deja revenue au stock : le billet ne doit pas partir.
        TicketOrderEntity order = order(TicketOrderStatus.AWAITING_PAYMENT);
        when(orders.findById(ORDER_ID)).thenReturn(Optional.of(order));
        when(holds.findByOrderId(ORDER_ID)).thenReturn(Optional.of(hold("EXPIRED")));

        authorized();

        assertEquals("REFUND_REQUIRED", order.getPaymentStatus());
        verify(issuance, never()).issueTickets(any(UUID.class));
    }

    @Test
    void theNormalCaseStillIssuesTheTicket() throws Exception {
        TicketOrderEntity order = order(TicketOrderStatus.AWAITING_PAYMENT);
        when(orders.findById(ORDER_ID)).thenReturn(Optional.of(order));
        when(holds.findByOrderId(ORDER_ID)).thenReturn(Optional.of(hold("CONSUMED")));

        authorized();

        assertEquals("CONFIRMED", order.getPaymentStatus());
        assertEquals(TicketOrderStatus.PAID, order.getStatus());
        verify(inventory).confirmSale(TICKET_TYPE_ID, 2);
        verify(issuance).issueTickets(ORDER_ID);
        verify(outbox, never()).publishRefundRequired(anyString(), any());
    }

    @Test
    void anAlreadyConfirmedOrderIsNotProcessedTwice() throws Exception {
        TicketOrderEntity order = order(TicketOrderStatus.PAID);
        order.setPaymentStatus("CONFIRMED");
        when(orders.findById(ORDER_ID)).thenReturn(Optional.of(order));

        authorized();

        verify(issuance, never()).issueTickets(any(UUID.class));
        verify(outbox, never()).publishRefundRequired(anyString(), any());
    }
}
