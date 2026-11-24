package com.yeyamo_mobile.api.ticket_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.domain.model.TicketOrderStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketOrderRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketOrderEntity;

/**
 * Les places d'une commande restee impayee reviennent au stock.
 *
 * <p>Sans ce balayage, elles restaient comptees dans
 * {@code quantity_reserved} indefiniment : la reservation de place passe en
 * {@code CONSUMED} a la creation de la commande, et
 * {@code releaseExpiredHolds} ne regarde que les {@code ACTIVE}.</p>
 */
class OrderExpiryServiceTest {

    private SpringTicketOrderRepository orders;
    private InventoryService inventory;
    private OrderExpiryService service;

    @BeforeEach
    void setup() {
        orders = mock(SpringTicketOrderRepository.class);
        inventory = mock(InventoryService.class);
        when(orders.save(any(TicketOrderEntity.class))).thenAnswer(call -> call.getArgument(0));
        service = new OrderExpiryService(orders, inventory);
    }

    private TicketOrderEntity order(TicketOrderStatus status) {
        TicketOrderEntity order = new TicketOrderEntity();
        order.setId(UUID.randomUUID());
        order.setStatus(status);
        order.setExpiresAt(Instant.now().minusSeconds(60));
        return order;
    }

    @Test
    void anUnpaidOrderGivesItsSeatsBack() {
        TicketOrderEntity order = order(TicketOrderStatus.AWAITING_PAYMENT);
        when(orders.findById(order.getId())).thenReturn(Optional.of(order));

        assertTrue(service.expire(order.getId()));

        // La liberation passe par le chemin existant, qui prend le verrou
        // pessimiste sur le type de billet.
        verify(inventory).compensateFailedPayment(order.getId());
        assertEquals(TicketOrderStatus.EXPIRED, order.getStatus());
        assertEquals("EXPIRED", order.getPaymentStatus());
    }

    @Test
    void anOrderStillBeingCreatedIsSweptToo() {
        TicketOrderEntity order = order(TicketOrderStatus.CREATED);
        when(orders.findById(order.getId())).thenReturn(Optional.of(order));

        assertTrue(service.expire(order.getId()));
        verify(inventory).compensateFailedPayment(order.getId());
    }

    @Test
    void aPaidOrderIsNeverTouched() {
        TicketOrderEntity order = order(TicketOrderStatus.PAID);
        when(orders.findById(order.getId())).thenReturn(Optional.of(order));

        assertFalse(service.expire(order.getId()));

        // Rendre les places d'une commande payee serait une survente.
        verify(inventory, never()).compensateFailedPayment(any(UUID.class));
        assertEquals(TicketOrderStatus.PAID, order.getStatus());
    }

    @Test
    void replayingIsHarmless() {
        TicketOrderEntity order = order(TicketOrderStatus.AWAITING_PAYMENT);
        when(orders.findById(order.getId())).thenReturn(Optional.of(order));

        assertTrue(service.expire(order.getId()));
        // Le second passage voit EXPIRED et s'arrete : l'ordonnanceur peut
        // repasser, et `compensateFailedPayment` n'est appele qu'une fois.
        assertFalse(service.expire(order.getId()));
        verify(inventory).compensateFailedPayment(order.getId());
    }

    @Test
    void anUnknownOrderIsNotAnError() {
        UUID missing = UUID.randomUUID();
        when(orders.findById(missing)).thenReturn(Optional.empty());
        assertFalse(service.expire(missing));
    }

    @Test
    void oneFailingOrderDoesNotStopTheOthers() {
        TicketOrderEntity broken = order(TicketOrderStatus.AWAITING_PAYMENT);
        TicketOrderEntity healthy = order(TicketOrderStatus.AWAITING_PAYMENT);
        when(orders.findExpiredAwaitingPayment(any(Instant.class)))
                .thenReturn(List.of(broken, healthy));
        when(orders.findById(broken.getId())).thenReturn(Optional.of(broken));
        when(orders.findById(healthy.getId())).thenReturn(Optional.of(healthy));
        // Une ligne en defaut : la place de l'autre doit quand meme revenir.
        org.mockito.Mockito.doThrow(new IllegalStateException("verrou indisponible"))
                .when(inventory).compensateFailedPayment(broken.getId());

        service.releaseExpiredOrders();

        verify(inventory).compensateFailedPayment(healthy.getId());
        assertEquals(TicketOrderStatus.EXPIRED, healthy.getStatus());
    }

    @Test
    void anEmptySweepDoesNothing() {
        when(orders.findExpiredAwaitingPayment(any(Instant.class))).thenReturn(List.of());
        service.releaseExpiredOrders();
        verify(orders, never()).save(any(TicketOrderEntity.class));
    }
}
