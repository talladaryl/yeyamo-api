package com.yeyamo_mobile.api.ticket_service.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import com.yeyamo_mobile.api.ticket_service.application.EventDetailsClient;
import com.yeyamo_mobile.api.ticket_service.application.InventoryService;
import com.yeyamo_mobile.api.ticket_service.application.OrderService;
import com.yeyamo_mobile.api.ticket_service.application.TicketIssuanceService;
import com.yeyamo_mobile.api.ticket_service.application.TicketManagementService;
import com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketTypeRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketEntity;
import com.yeyamo_mobile.api.ticket_service.partner.PartnerStatusGuard;

/**
 * F3.1 -- « Mes billets » annonce l'evenement, pas son identifiant.
 *
 * <p><strong>Le constat.</strong> La carte d'un billet affichait « Billet »,
 * puis « Evenement : 9c4d1f08-4a20-4c71-9f25-7b6c1e0a33d2 ». La cause est ici :
 * {@code TicketSummary} ne portait que {@code eventId}, et aucun autre champ ne
 * situait le billet. La date montree etait celle de l'EMISSION, donc « 12 mars »
 * pour un concert du 4 avril.</p>
 *
 * <p>Ce test verifie les trois champs ajoutes, le fait que chaque evenement est
 * lu UNE SEULE FOIS quelle que soit la quantite de billets, et qu'un evenement
 * muet laisse les champs nuls plutot que de retomber sur l'identifiant.</p>
 */
class MyTicketsCarryEventNameTest {

    private static final String CONCERT = "11111111-1111-1111-1111-111111111111";
    private static final String FESTIVAL = "22222222-2222-2222-2222-222222222222";
    private static final Instant START = Instant.parse("2027-04-04T18:00:00Z");
    private static final UUID COVER = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private final TicketIssuanceService issuance = mock(TicketIssuanceService.class);
    private final EventDetailsClient events = mock(EventDetailsClient.class);
    private final SpringTicketTypeRepository types = mock(SpringTicketTypeRepository.class);

    private UserTicketController controller() {
        return new UserTicketController(mock(InventoryService.class), mock(OrderService.class), issuance,
                mock(TicketManagementService.class), mock(PartnerStatusGuard.class), types, events);
    }

    private static TicketEntity ticket(String eventId, String serial) {
        TicketEntity ticket = new TicketEntity();
        ticket.setId(UUID.randomUUID());
        ticket.setEventId(eventId);
        ticket.setSerialNumber(serial);
        ticket.setStatus(TicketStatus.VALID);
        ticket.setIssuedAt(Instant.parse("2027-03-12T08:00:00Z"));
        ticket.setTicketTypeId(UUID.randomUUID());
        return ticket;
    }

    private static EventDetailsClient.EventDetails details(String id, String title, Instant startAt, UUID cover) {
        return new EventDetailsClient.EventDetails(UUID.fromString(id), 500, "partner-1", "owner-1",
                startAt, startAt.plus(3, ChronoUnit.HOURS), "CM", title, null, "Palais des sports",
                "PUBLISHED", cover);
    }

    private List<UserTicketController.TicketSummary> list() {
        when(types.findById(any())).thenReturn(Optional.empty());
        return controller().getMyTickets(null,
                new UsernamePasswordAuthenticationToken("user-1", "n/a", List.of())).getBody();
    }

    @Test
    @DisplayName("Le nom, la date et la couverture de l'evenement arrivent sur chaque billet")
    void summaryCarriesEventFields() {
        when(issuance.getUserTickets("user-1", null))
                .thenReturn(List.of(ticket(CONCERT, "A-1"), ticket(CONCERT, "A-2")));
        when(events.find(CONCERT)).thenReturn(Optional.of(details(CONCERT, "Concert de Daryl", START, COVER)));

        List<UserTicketController.TicketSummary> summaries = list();

        assertAll(
                () -> assertEquals(2, summaries.size()),
                () -> assertEquals("Concert de Daryl", summaries.get(0).eventTitle()),
                () -> assertEquals(START, summaries.get(0).eventStartsAt()),
                () -> assertEquals(COVER, summaries.get(0).eventCoverMediaId()),
                () -> assertEquals("Concert de Daryl", summaries.get(1).eventTitle()));
    }

    @Test
    @DisplayName("La date annoncee est celle de la seance, pas celle de l'emission")
    void startsAtIsNotIssuedAt() {
        when(issuance.getUserTickets("user-1", null)).thenReturn(List.of(ticket(CONCERT, "A-1")));
        when(events.find(CONCERT)).thenReturn(Optional.of(details(CONCERT, "Concert de Daryl", START, COVER)));

        UserTicketController.TicketSummary summary = list().get(0);

        assertAll(
                () -> assertEquals(START, summary.eventStartsAt()),
                () -> assertEquals(Instant.parse("2027-03-12T08:00:00Z"), summary.issuedAt()),
                () -> assertTrue(summary.eventStartsAt().isAfter(summary.issuedAt())));
    }

    @Test
    @DisplayName("Chaque evenement est lu une seule fois, quelle que soit la quantite")
    void eachEventIsResolvedOnce() {
        when(issuance.getUserTickets("user-1", null)).thenReturn(List.of(
                ticket(CONCERT, "A-1"), ticket(CONCERT, "A-2"), ticket(CONCERT, "A-3"),
                ticket(FESTIVAL, "B-1"), ticket(FESTIVAL, "B-2")));
        when(events.find(CONCERT)).thenReturn(Optional.of(details(CONCERT, "Concert de Daryl", START, COVER)));
        when(events.find(FESTIVAL)).thenReturn(Optional.of(details(FESTIVAL, "Festival Ngondo", START, null)));

        List<UserTicketController.TicketSummary> summaries = list();

        assertAll(
                () -> assertEquals(5, summaries.size()),
                () -> verify(events, times(1)).find(CONCERT),
                () -> verify(events, times(1)).find(FESTIVAL),
                () -> assertEquals("Festival Ngondo", summaries.get(4).eventTitle()));
    }

    @Test
    @DisplayName("Un evenement muet laisse les champs nuls, jamais l'identifiant")
    void silentEventLeavesFieldsNull() {
        when(issuance.getUserTickets("user-1", null)).thenReturn(List.of(ticket(CONCERT, "A-1")));
        when(events.find(CONCERT)).thenReturn(Optional.empty());

        UserTicketController.TicketSummary summary = list().get(0);

        assertAll(
                () -> assertNull(summary.eventTitle()),
                () -> assertNull(summary.eventStartsAt()),
                () -> assertNull(summary.eventCoverMediaId()),
                // L'identifiant reste disponible pour la navigation, mais il n'a
                // jamais pris la place du nom.
                () -> assertEquals(CONCERT, summary.eventId()));
    }

    @Test
    @DisplayName("La couverture de l'evenement traverse le contrat interne")
    void internalContractCarriesCover() {
        EventDetailsClient.EventDetails resolved = details(CONCERT, "Concert de Daryl", START, COVER);
        assertEquals(COVER, resolved.coverMediaId());
    }
}
