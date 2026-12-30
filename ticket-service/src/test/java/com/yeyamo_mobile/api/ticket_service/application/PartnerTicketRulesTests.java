package com.yeyamo_mobile.api.ticket_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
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
 * La billetterie d'un partenaire : devise du pays, capacité, périodes de vente et
 * limites une fois la première vente faite.
 */
class PartnerTicketRulesTests {

    private static final String EVENT = "11111111-1111-4111-8111-111111111111";
    private static final Instant START = Instant.parse("2027-01-15T18:00:00Z");
    /** La fin de l'evenement double : trois heures apres son debut, comme `details(...)`. */
    private static final Instant EVENT_END = START.plusSeconds(10_800);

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
        configuration.setSalesStartAt(Instant.now());
        configuration.setSalesEndAt(START);
        configuration.setStatus("ACTIVE");
        when(configs.findById(configuration.getId())).thenReturn(Optional.of(configuration));
        when(configs.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(types.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(types.findBySaleConfigurationId(configuration.getId())).thenReturn(List.of());
        when(events.require(EVENT)).thenReturn(details("CM", 100));
        when(events.find(EVENT)).thenReturn(Optional.of(details("CM", 100)));
    }

    // ----------------------------------------------------------------- devise

    @Test
    @DisplayName("Un événement camerounais donne XAF, pas XOF")
    void cameroonGivesCentralAfricanFranc() {
        assertEquals("XAF", CurrencyByCountry.of("CM"));
        assertEquals("XAF", CurrencyByCountry.of("ga"));
        assertEquals("XOF", CurrencyByCountry.of("CI"));
        assertEquals("XOF", CurrencyByCountry.of("SN"));
        // Un pays inconnu ne donne aucune devise : à l'appelant de décider.
        assertNull(CurrencyByCountry.of("FR"));
        assertNull(CurrencyByCountry.of(null));
    }

    @Test
    @DisplayName("La devise du pays de l'événement prime sur celle que le client propose")
    void countryCurrencyWinsOverTheClient() {
        when(configs.findByEventId(EVENT)).thenReturn(Optional.empty());

        TicketSaleConfigurationEntity saved = service.configure(new TicketManagementService.SaleConfig(
                EVENT, "partner-1", Instant.now(), START, 10, "XOF"));

        assertEquals("XAF", saved.getCurrency());
    }

    // ---------------------------------------------- configuration automatique

    @Test
    @DisplayName("Le premier type de billet crée la configuration de vente")
    void firstTypeCreatesTheConfiguration() {
        when(configs.findByEventId(EVENT)).thenReturn(Optional.empty());

        TicketSaleConfigurationEntity created = service.configurationFor(EVENT, "partner-1");

        assertEquals("partner-1", created.getPartnerId());
        assertEquals("XAF", created.getCurrency());
        // Le partenaire vient d'event-service, jamais du client.
        verify(events).require(EVENT);
    }

    @Test
    @DisplayName("Configurer la billetterie d'un événement qui n'est pas le sien est refusé")
    void configurationIsScopedToTheOwningPartner() {
        when(configs.findByEventId(EVENT)).thenReturn(Optional.empty());

        assertThrows(SecurityException.class, () -> service.configurationFor(EVENT, "partner-2"));
    }

    // --------------------------------------------------------------- capacité

    @Test
    @DisplayName("La somme des quantités ne dépasse pas la capacité de l'événement")
    void capacityIsEnforced() {
        TicketTypeEntity existing = type(80, "ACTIVE");
        when(types.findBySaleConfigurationId(configuration.getId())).thenReturn(List.of(existing));

        // T2-C 4.2 : une categorie au plus une fois par evenement. Le type existant
        // et `typeConfig` portent tous deux le code « STD », qui se resout en
        // STANDARD : il faut donc une AUTRE categorie pour atteindre le controle
        // de capacite, qui est ce que ce test verifie.
        var refused = assertThrows(TicketManagementService.TicketCapacityExceededException.class,
                () -> service.type(configuration.getId(), "partner-1",
                        typeConfig(30, new BigDecimal("1000"),
                                com.yeyamo_mobile.api.ticket_service.domain.model.TicketCategory.VIP)));

        assertEquals(100, refused.getCapacity());
        assertEquals(110, refused.getRequested());
    }

    @Test
    @DisplayName("Sans capacité définie, aucune limite de quantité")
    void noCapacityMeansNoLimit() {
        when(events.require(EVENT)).thenReturn(details("CM", null));

        assertEquals(500, service.type(configuration.getId(), "partner-1",
                typeConfig(500, new BigDecimal("1000"))).getQuantityTotal());
    }

    // --------------------------------------------------- périodes de vente

    /**
     * RÈGLE RENVERSÉE PAR H2 1.2.
     *
     * <p>Cette vérification affirmait « par défaut, la vente court de maintenant
     * au DÉBUT de l'événement ». C'était bien le comportement, et c'était le
     * défaut : la vente fermait au moment où le public arrive, alors qu'on vend
     * des billets à l'entrée. Pire, cette borne est un instantané — déplacer
     * l'événement ne la rouvrait pas. En production, le concert du 29 décembre
     * avait une vente fermée depuis le 23, une heure après la création de sa
     * configuration, et l'écran annonçait « aucun billet disponible » pour un
     * billet gratuit avec 500 places libres.</p>
     *
     * <p>La règle est maintenant : jusqu'à la FIN de l'événement.</p>
     */
    @Test
    @DisplayName("Par défaut, la vente court de maintenant à la fin de l'événement (H2 1.2)")
    void salesPeriodDefaultsToTheEventEnd() {
        TicketTypeEntity created = service.type(configuration.getId(), "partner-1",
                new TicketManagementService.TypeConfig("STD", "Standard", null, new BigDecimal("1000"), 10,
                        null, null, null, null));

        assertEquals(EVENT_END, created.getSalesEndAt(),
                "la vente doit courir jusqu'a la fin, pas jusqu'au debut");
    }

    /** Un partenaire garde le droit de fermer sa vente plus tôt. */
    @Test
    @DisplayName("Une fin de vente plus tôt que la fin de l'événement est acceptée")
    void aPartnerMayCloseSalesEarlier() {
        Instant earlier = START.plusSeconds(3600);

        TicketTypeEntity created = service.type(configuration.getId(), "partner-1",
                new TicketManagementService.TypeConfig("STD", "Standard", null, new BigDecimal("1000"), 10,
                        Instant.now(), earlier, null, null));

        assertEquals(earlier, created.getSalesEndAt());
    }

    @Test
    @DisplayName("Une vente qui finit après la FIN de l'événement est refusée")
    void salesPeriodCannotOutlastTheEvent() {
        assertThrows(TicketManagementService.TicketSalesPeriodInvalidException.class,
                () -> service.type(configuration.getId(), "partner-1",
                        new TicketManagementService.TypeConfig("STD", "Standard", null, new BigDecimal("1000"), 10,
                                Instant.now(), EVENT_END.plusSeconds(3600), null, null)));
    }

    // --------------------------------------------------------- après la vente

    @Test
    @DisplayName("Supprimer un type qui a vendu est refusé, le désactiver reste permis")
    void soldTypeCannotBeDeletedButCanBeDisabled() {
        TicketTypeEntity sold = type(50, "ACTIVE");
        when(types.findById(sold.getId())).thenReturn(Optional.of(sold));
        when(tickets.countIssuedForType(sold.getId())).thenReturn(7L);

        var refused = assertThrows(TicketManagementService.TicketTypeHasSalesException.class,
                () -> service.deleteType(sold.getId(), "partner-1"));
        assertEquals(7L, refused.getIssued());
        verify(types, never()).delete(any());

        assertEquals("INACTIVE", service.setTypeActive(sold.getId(), "partner-1", false).getStatus());
    }

    @Test
    @DisplayName("Un type sans vente peut être supprimé")
    void unsoldTypeCanBeDeleted() {
        TicketTypeEntity unsold = type(50, "ACTIVE");
        when(types.findById(unsold.getId())).thenReturn(Optional.of(unsold));
        when(tickets.countIssuedForType(unsold.getId())).thenReturn(0L);

        service.deleteType(unsold.getId(), "partner-1");

        verify(types).delete(unsold);
    }

    @Test
    @DisplayName("La quantité d'un type ne descend pas sous les billets émis")
    void quantityCannotFallBelowIssued() {
        TicketTypeEntity sold = type(50, "ACTIVE");
        when(types.findById(sold.getId())).thenReturn(Optional.of(sold));
        when(tickets.countIssuedForType(sold.getId())).thenReturn(12L);

        var refused = assertThrows(TicketManagementService.TicketQuantityBelowSoldException.class,
                () -> service.updateType(sold.getId(), "partner-1", typeConfig(10, new BigDecimal("1000"))));

        assertEquals(12L, refused.getIssued());
    }

    @Test
    @DisplayName("Au-dessus des billets émis, la quantité se modifie")
    void quantityCanBeRaisedAboveIssued() {
        TicketTypeEntity sold = type(50, "ACTIVE");
        when(types.findById(sold.getId())).thenReturn(Optional.of(sold));
        when(tickets.countIssuedForType(sold.getId())).thenReturn(12L);

        assertEquals(60, service.updateType(sold.getId(), "partner-1",
                typeConfig(60, new BigDecimal("1500"))).getQuantityTotal());
    }

    @Test
    @DisplayName("event-service muet : l'écriture est refusée, jamais acceptée à l'aveugle")
    void unavailableEventServiceRefusesWrites() {
        when(events.require(EVENT)).thenThrow(new EventDetailsClient.DependencyUnavailableException());

        assertThrows(EventDetailsClient.DependencyUnavailableException.class,
                () -> service.type(configuration.getId(), "partner-1", typeConfig(10, new BigDecimal("1000"))));
    }

    // --------------------------------------------------------------- outils

    private static EventDetailsClient.EventDetails details(String country, Integer capacity) {
        return new EventDetailsClient.EventDetails(UUID.fromString(EVENT), capacity, "partner-1", "owner-1",
                START, START.plusSeconds(10_800), country, "Concert", null, "Place du Gouvernement", "PUBLISHED",
                null);
    }

    private TicketTypeEntity type(int quantity, String status) {
        TicketTypeEntity type = new TicketTypeEntity();
        type.setId(UUID.randomUUID());
        type.setSaleConfigurationId(configuration.getId());
        type.setCode("STD");
        type.setName("Standard");
        type.setPrice(new BigDecimal("1000"));
        type.setQuantityTotal(quantity);
        type.setQuantityReserved(0);
        type.setQuantitySold(0);
        type.setStatus(status);
        return type;
    }

    private TicketManagementService.TypeConfig typeConfig(int quantity, BigDecimal price) {
        return typeConfig(quantity, price, null);
    }

    /** T2-C 4.2 : la categorie, explicite quand le test en depend. */
    private TicketManagementService.TypeConfig typeConfig(int quantity, BigDecimal price,
            com.yeyamo_mobile.api.ticket_service.domain.model.TicketCategory category) {
        return new TicketManagementService.TypeConfig("STD", "Standard", null, price, quantity,
                Instant.now(), START.minusSeconds(3600), null, null, category);
    }
}
