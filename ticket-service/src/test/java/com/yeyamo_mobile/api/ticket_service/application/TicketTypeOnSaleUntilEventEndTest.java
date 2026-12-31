package com.yeyamo_mobile.api.ticket_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringEventStaffAssignmentRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketSaleConfigurationRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketTypeRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketSaleConfigurationEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketTypeEntity;

/**
 * H2 1.2 - Un billet est en vente jusqu'a la FIN de l'evenement, et l'ecran sait
 * pourquoi il n'y a rien a acheter.
 *
 * <p><strong>Ce qu'on a constate.</strong> Le concert du 29 decembre affichait
 * « aucun billet disponible » pour un billet GRATUIT avec cinq cents places
 * libres. Deux defauts superposes :</p>
 * <ol>
 *   <li>la fin de vente par defaut etait le DEBUT de l'evenement
 *       ({@code TicketManagementService:223-231}), et c'est un instantane :
 *       deplacer l'evenement ne la rouvrait pas. En base, la vente du concert
 *       etait fermee depuis le 23 decembre, une heure apres la creation de sa
 *       configuration ;</li>
 *   <li>{@code availableTypes} rend une liste vide dans QUATRE situations
 *       differentes, et l'ecran les confondait toutes en « Aucun billet
 *       disponible » : aucun billet propose, vente pas encore ouverte, vente
 *       terminee, tout vendu.</li>
 * </ol>
 *
 * <p>Ce test couvre les deux : la borne de la fenetre, et les quatre etats.</p>
 */
class TicketTypeOnSaleUntilEventEndTest {

    private static final String EVENT = "88266aca-b596-4c4e-ab3e-b913aeadd4c0";
    /*
     * G4. Ces deux bornes etaient FIXES, au 29 et au 30 decembre 2026 : c'etait
     * le concert reel qui avait revele le defaut. Passee cette date, l'evenement
     * est dans le passe, la vente est fermee, et les cinq scenarios tombaient --
     * ce qui s'est produit le 31 decembre. Les bornes sont desormais relatives a
     * l'instant de l'essai : l'evenement est demain, comme il l'etait quand ce
     * test a ete ecrit. L'ECART de vingt-quatre heures entre debut et fin est
     * conserve, parce que c'est lui que les assertions mesurent.
     */
    private static final Instant EVENT_START = Instant.now().plus(Duration.ofDays(1));
    private static final Instant EVENT_END = EVENT_START.plus(Duration.ofDays(1));

    private final SpringTicketSaleConfigurationRepository configs =
            mock(SpringTicketSaleConfigurationRepository.class);
    private final SpringTicketTypeRepository types = mock(SpringTicketTypeRepository.class);
    private final SpringEventStaffAssignmentRepository staff = mock(SpringEventStaffAssignmentRepository.class);
    private final EventDetailsClient events = mock(EventDetailsClient.class);
    private final SpringTicketRepository tickets = mock(SpringTicketRepository.class);

    private TicketManagementService service;
    private TicketSaleConfigurationEntity configuration;

    @BeforeEach
    void setUp() {
        service = new TicketManagementService(configs, types, staff, events, tickets);
        configuration = new TicketSaleConfigurationEntity();
        configuration.setId(UUID.randomUUID());
        configuration.setEventId(EVENT);
        configuration.setPartnerId("partner-1");
        configuration.setCurrency("XAF");
        configuration.setStatus("ACTIVE");
        configuration.setSalesStartAt(Instant.now().minus(Duration.ofDays(4)));
        configuration.setSalesEndAt(EVENT_END);
        when(configs.findById(configuration.getId())).thenReturn(Optional.of(configuration));
        when(configs.findByEventId(EVENT)).thenReturn(Optional.of(configuration));
        when(configs.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(types.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(types.findBySaleConfigurationId(configuration.getId())).thenReturn(List.of());
        when(events.require(EVENT)).thenReturn(details());
        when(events.find(EVENT)).thenReturn(Optional.of(details()));
    }

    // ------------------------------------------- la borne de la fenetre

    @Test
    @DisplayName("Sans fenetre demandee, la vente court jusqu'a la FIN de l'evenement")
    void withoutARequestedWindowSalesRunUntilTheEventEnd() {
        TicketTypeEntity created = service.type(configuration.getId(), "partner-1",
                new TicketManagementService.TypeConfig("STD", "Standard", null, BigDecimal.ZERO, 500,
                        null, null, null, null));

        assertEquals(EVENT_END, created.getSalesEndAt(),
                "c'etait le DEBUT de l'evenement : la vente fermait a l'ouverture des portes");
    }

    /**
     * La configuration creee automatiquement suit la meme regle.
     *
     * <p>C'est elle qui portait, en production, une fin de vente au 23 decembre
     * pour un concert du 29.</p>
     */
    @Test
    @DisplayName("La configuration creee automatiquement se termine a la fin de l'evenement")
    void theAutomaticConfigurationEndsAtTheEventEnd() {
        when(configs.findByEventId(EVENT)).thenReturn(Optional.empty());

        TicketSaleConfigurationEntity created = service.configurationFor(EVENT, "partner-1");

        assertEquals(EVENT_END, created.getSalesEndAt());
    }

    // --------------------------------------------------- les quatre etats

    @Test
    @DisplayName("Aucun billet propose : NO_TICKETS")
    void noTicketTypeAtAllIsNoTickets() {
        when(types.findActiveTypesByConfiguration(configuration.getId())).thenReturn(List.of());

        assertEquals(TicketManagementService.SalesState.NO_TICKETS, service.salesState(EVENT));
    }

    @Test
    @DisplayName("Aucune billetterie du tout : NO_TICKETS")
    void noConfigurationIsNoTickets() {
        when(configs.findByEventId(EVENT)).thenReturn(Optional.empty());

        assertEquals(TicketManagementService.SalesState.NO_TICKETS, service.salesState(EVENT));
    }

    @Test
    @DisplayName("Un billet en vente avec du stock : ON_SALE")
    void aTypeOnSaleWithStockIsOnSale() {
        when(types.findActiveTypesByConfiguration(configuration.getId()))
                .thenReturn(List.of(type(500, 0, null, EVENT_END)));

        assertEquals(TicketManagementService.SalesState.ON_SALE, service.salesState(EVENT));
    }

    /** Le cas exact du concert du 29 decembre, avant correction. */
    @Test
    @DisplayName("Fenetre passee, stock plein : SALES_CLOSED, jamais « aucun billet »")
    void aClosedWindowWithStockIsSalesClosed() {
        when(types.findActiveTypesByConfiguration(configuration.getId()))
                .thenReturn(List.of(type(500, 0, null, Instant.now().minus(Duration.ofDays(3)))));

        assertEquals(TicketManagementService.SalesState.SALES_CLOSED, service.salesState(EVENT),
                "cinq cents places libres ne sont pas « aucun billet »");
    }

    @Test
    @DisplayName("Fenetre a venir : SALES_NOT_OPEN")
    void aFutureWindowIsSalesNotOpen() {
        when(types.findActiveTypesByConfiguration(configuration.getId()))
                .thenReturn(List.of(type(50, 0, Instant.now().plus(Duration.ofDays(1)), EVENT_END)));

        assertEquals(TicketManagementService.SalesState.SALES_NOT_OPEN, service.salesState(EVENT));
    }

    @Test
    @DisplayName("Vente ouverte mais tout vendu : SOLD_OUT")
    void anOpenWindowWithNoStockIsSoldOut() {
        when(types.findActiveTypesByConfiguration(configuration.getId()))
                .thenReturn(List.of(type(50, 50, null, EVENT_END)));

        assertEquals(TicketManagementService.SalesState.SOLD_OUT, service.salesState(EVENT));
    }

    /**
     * « Epuise » ne se dit que d'une vente OUVERTE.
     *
     * <p>Un billet dont la vente n'a pas commence et dont le stock serait nul ne
     * doit pas s'annoncer epuise : rien n'a encore ete vendu.</p>
     */
    @Test
    @DisplayName("Stock nul avant l'ouverture : SALES_NOT_OPEN, pas SOLD_OUT")
    void noStockBeforeOpeningIsNotSoldOut() {
        when(types.findActiveTypesByConfiguration(configuration.getId()))
                .thenReturn(List.of(type(0, 0, Instant.now().plus(Duration.ofDays(1)), EVENT_END)));

        assertEquals(TicketManagementService.SalesState.SALES_NOT_OPEN, service.salesState(EVENT));
    }

    /** Un billet en vente l'emporte sur un autre deja ferme. */
    @Test
    @DisplayName("Un seul billet en vente suffit : ON_SALE")
    void oneTypeOnSaleWinsOverAClosedOne() {
        when(types.findActiveTypesByConfiguration(configuration.getId())).thenReturn(List.of(
                type(0, 0, null, Instant.now().minus(Duration.ofDays(1))),
                type(10, 0, null, EVENT_END)));

        assertEquals(TicketManagementService.SalesState.ON_SALE, service.salesState(EVENT));
    }

    /** Une billetterie suspendue par le partenaire ferme la vente. */
    @Test
    @DisplayName("Une configuration qui n'est pas ACTIVE ferme la vente")
    void anInactiveConfigurationClosesSales() {
        configuration.setStatus("SUSPENDED");
        when(types.findActiveTypesByConfiguration(configuration.getId()))
                .thenReturn(List.of(type(500, 0, null, EVENT_END)));

        assertEquals(TicketManagementService.SalesState.SALES_CLOSED, service.salesState(EVENT));
    }

    // ---- doublures ------------------------------------------------------

    private TicketTypeEntity type(int total, int sold, Instant from, Instant to) {
        TicketTypeEntity type = new TicketTypeEntity();
        type.setId(UUID.randomUUID());
        type.setSaleConfigurationId(configuration.getId());
        type.setCode("STD");
        type.setName("Standard");
        type.setPrice(BigDecimal.ZERO);
        type.setQuantityTotal(total);
        type.setQuantitySold(sold);
        type.setQuantityReserved(0);
        type.setStatus("ACTIVE");
        type.setSalesStartAt(from);
        type.setSalesEndAt(to);
        return type;
    }

    private EventDetailsClient.EventDetails details() {
        return new EventDetailsClient.EventDetails(UUID.fromString(EVENT), 1000, "partner-1", "owner-1",
                EVENT_START, EVENT_END, "CM", "Concert Daryl", null, "Palais des sports", "PUBLISHED",
                null);
    }
}
