package com.yeyamo_mobile.api.ticket_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.domain.model.TicketOrderStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketHoldRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketOrderRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketSaleConfigurationRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketTypeRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketHoldEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketOrderEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketSaleConfigurationEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketTypeEntity;

/**
 * Un billet gratuit est émis sans paiement ; un billet payant coûte au moins le
 * minimum de l'agrégateur ; et l'acheteur ne paie aucun supplément.
 */
class FreeTicketAndFeeTests {

    private final SpringTicketOrderRepository orders = mock(SpringTicketOrderRepository.class);
    private final SpringTicketHoldRepository holds = mock(SpringTicketHoldRepository.class);
    private final SpringTicketTypeRepository ticketTypes = mock(SpringTicketTypeRepository.class);
    private final SpringTicketSaleConfigurationRepository configurations =
            mock(SpringTicketSaleConfigurationRepository.class);
    private final OutboxService outbox = mock(OutboxService.class);
    private final SpringTicketRepository tickets = mock(SpringTicketRepository.class);
    private final InventoryService inventory = mock(InventoryService.class);
    private final TicketIssuanceService issuance = mock(TicketIssuanceService.class);

    private OrderService service;
    private TicketHoldEntity hold;
    private TicketTypeEntity type;

    @BeforeEach
    void setUp() {
        service = new OrderService(orders, holds, ticketTypes, configurations, outbox, tickets, inventory,
                issuance, BigDecimal.ZERO);

        hold = new TicketHoldEntity();
        hold.setId(UUID.randomUUID());
        hold.setUserId("user-1");
        hold.setEventId("event-1");
        hold.setTicketTypeId(UUID.randomUUID());
        hold.setQuantity(2);
        hold.setStatus("ACTIVE");
        hold.setExpiresAt(Instant.now().plusSeconds(600));
        when(holds.findById(hold.getId())).thenReturn(Optional.of(hold));

        type = new TicketTypeEntity();
        type.setId(hold.getTicketTypeId());
        type.setSaleConfigurationId(UUID.randomUUID());
        type.setPrice(BigDecimal.ZERO);
        when(ticketTypes.findById(type.getId())).thenReturn(Optional.of(type));

        TicketSaleConfigurationEntity configuration = new TicketSaleConfigurationEntity();
        configuration.setId(type.getSaleConfigurationId());
        configuration.setPartnerId("partner-1");
        configuration.setCurrency("XAF");
        when(configurations.findById(configuration.getId())).thenReturn(Optional.of(configuration));

        when(orders.save(any(TicketOrderEntity.class))).thenAnswer(invocation -> {
            TicketOrderEntity saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(UUID.randomUUID());
            }
            when(orders.findById(saved.getId())).thenReturn(Optional.of(saved));
            return saved;
        });
        when(tickets.countFreeTicketsHeld(anyString(), anyString())).thenReturn(0L);
    }

    @Test
    @DisplayName("Une commande gratuite est confirmée sur place, sans commande de paiement")
    void freeOrderIsConfirmedWithoutPayment() {
        TicketOrderEntity order = service.createOrder(
                new OrderService.CreateOrderRequest(hold.getId(), "user-1", null, null, null, null));

        assertEquals(0, order.getTotalAmount().signum());
        assertEquals("CONFIRMED", order.getPaymentStatus());
        assertEquals(TicketOrderStatus.PAID, order.getStatus());
        // La place est consommée et les billets émis avec leur QR.
        verify(inventory).confirmSale(type.getId(), 2);
        verify(issuance).issueTickets(order.getId());
        // Aucune demande de paiement n'est publiée.
        verify(outbox, never()).publishPaymentRequested(anyString(), anyString(), anyString(), any(),
                anyString(), anyString(), anyString(), anyString(), anyMap());
    }

    @Test
    @DisplayName("Un billet gratuit ne demande ni opérateur ni numéro")
    void freeOrderNeedsNoPaymentDetails() {
        TicketOrderEntity order = service.createOrder(
                new OrderService.CreateOrderRequest(hold.getId(), "user-1", null, null, null, null));

        assertEquals(null, order.getPaymentOperator());
        assertEquals(null, order.getPaymentPhoneNumber());
        assertEquals(null, order.getPaymentCountryCode());
    }

    @Test
    @DisplayName("Au-delà de dix billets gratuits pour un même événement, la commande est refusée")
    void freeTicketLimitIsEnforced() {
        when(tickets.countFreeTicketsHeld("user-1", "event-1")).thenReturn(9L);

        OrderService.FreeTicketLimitReachedException refused = assertThrows(
                OrderService.FreeTicketLimitReachedException.class,
                () -> service.createOrder(new OrderService.CreateOrderRequest(hold.getId(), "user-1", null, null, null, null)));

        assertEquals(OrderService.FREE_TICKETS_PER_EVENT, refused.getLimit());
        verify(issuance, never()).issueTickets(any());
        verify(inventory, never()).confirmSale(any(), anyInt());
    }

    @Test
    @DisplayName("Exactement dix billets gratuits passent")
    void freeTicketLimitAllowsExactlyTen() {
        when(tickets.countFreeTicketsHeld("user-1", "event-1")).thenReturn(8L);

        TicketOrderEntity order = service.createOrder(
                new OrderService.CreateOrderRequest(hold.getId(), "user-1", null, null, null, null));

        assertEquals(TicketOrderStatus.PAID, order.getStatus());
    }

    @Test
    @DisplayName("L'acheteur ne paie aucun supplément : le total est le prix du partenaire")
    void buyerPaysThePartnerPrice() {
        type.setPrice(new BigDecimal("1000"));

        TicketOrderEntity order = service.createOrder(new OrderService.CreateOrderRequest(
                hold.getId(), "user-1", null, "mtn", "+237690123456", "CM"));

        assertEquals(0, new BigDecimal("2000").compareTo(order.getTotalAmount()));
        assertEquals(0, order.getServiceFee().signum());
    }

    // ------------------------------------------------- moyen de paiement exige

    @Test
    @DisplayName("La requete accepte une commande sans operateur ni numero : c'est le billet gratuit")
    void requestSchemaAllowsAnOrderWithoutPaymentDetails() {
        try (jakarta.validation.ValidatorFactory factory =
                jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var request = new com.yeyamo_mobile.api.ticket_service.interfaces.rest.UserTicketController
                    .CreateOrderRequest(UUID.randomUUID(), null, null, null);
            // Exiger ces deux champs dans le schema rendait le billet gratuit
            // inatteignable : la requete etait refusee avant d'atteindre OrderService.
            assertTrue(factory.getValidator().validate(request).isEmpty());
        }
    }

    @Test
    @DisplayName("Un operateur mal ecrit reste refuse par le schema")
    void requestSchemaStillRejectsAMalformedOperator() {
        try (jakarta.validation.ValidatorFactory factory =
                jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var request = new com.yeyamo_mobile.api.ticket_service.interfaces.rest.UserTicketController
                    .CreateOrderRequest(UUID.randomUUID(), null, "western-union", "0690123456");
            assertEquals(2, factory.getValidator().validate(request).size());
        }
    }

    @Test
    @DisplayName("Un billet payant sans operateur est refuse en 400, pas en erreur serveur")
    void paidOrderWithoutOperatorIsRefusedByCode() {
        type.setPrice(new BigDecimal("1000"));

        OrderService.PaymentDetailsRequiredException refused = assertThrows(
                OrderService.PaymentDetailsRequiredException.class,
                () -> service.createOrder(new OrderService.CreateOrderRequest(
                        hold.getId(), "user-1", null, null, null, "CM")));

        assertEquals("PAYMENT_OPERATOR_REQUIRED", refused.getCode());
        verify(issuance, never()).issueTickets(any());
    }

    @Test
    @DisplayName("Un billet payant sans numero est refuse en 400")
    void paidOrderWithoutPhoneIsRefusedByCode() {
        type.setPrice(new BigDecimal("1000"));

        OrderService.PaymentDetailsRequiredException refused = assertThrows(
                OrderService.PaymentDetailsRequiredException.class,
                () -> service.createOrder(new OrderService.CreateOrderRequest(
                        hold.getId(), "user-1", null, "mtn", null, "CM")));

        assertEquals("PAYMENT_PHONE_REQUIRED", refused.getCode());
    }

    // --------------------------------------------------------------- barème

    @Test
    @DisplayName("Un prix entre 1 et 99 FCFA est refusé, 0 et 100 sont acceptés")
    void priceFloorIsEnforced() {
        TicketManagementService management = new TicketManagementService(configurations, ticketTypes,
                mock(com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringEventStaffAssignmentRepository.class));

        management.validatePrice(BigDecimal.ZERO);
        management.validatePrice(new BigDecimal("100"));
        TicketManagementService.TicketPriceTooLowException refused = assertThrows(
                TicketManagementService.TicketPriceTooLowException.class,
                () -> management.validatePrice(new BigDecimal("50")));
        assertEquals(0, FeeSchedule.MINIMUM_PAID_PRICE.compareTo(refused.getMinimum()));
    }

    @Test
    @DisplayName("Le partenaire reçoit 95 FCFA pour un billet à 100 FCFA")
    void partnerShareIsPriceMinusTheDeductions() {
        FeeSchedule fees = new FeeSchedule(new BigDecimal("0.03"), new BigDecimal("0.015"));

        assertEquals(0, new BigDecimal("0.045").compareTo(fees.totalRate()));
        assertEquals(0, new BigDecimal("95").compareTo(fees.partnerShare(new BigDecimal("100"))));
        assertEquals(0, new BigDecimal("4775").compareTo(fees.partnerShare(new BigDecimal("5000"))));
        // Un billet gratuit ne rapporte rien et ne coûte rien.
        assertEquals(0, fees.partnerShare(BigDecimal.ZERO).signum());
        assertTrue(fees.partnerShare(null).signum() == 0);
    }
}
