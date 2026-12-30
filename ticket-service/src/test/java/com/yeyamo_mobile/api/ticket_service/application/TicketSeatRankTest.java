package com.yeyamo_mobile.api.ticket_service.application;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.domain.model.TicketStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketHoldRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketOrderRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.crypto.QrTokenService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;

/**
 * F3.2 -- « Billet 2 sur 3 ».
 *
 * <p><strong>Le constat.</strong> Une commande de trois places emet DEJA trois
 * billets, chacun avec son numero de serie et son QR : la boucle d'emission le
 * fait depuis l'origine. Mais rien ne le DISAIT. Les trois ecrans etaient
 * identiques, et la personne ne savait ni lequel presenter a l'entree, ni
 * combien elle en avait.</p>
 *
 * <p>Le rang est DEDUIT, jamais stocke : une colonne devrait etre maintenue a
 * chaque annulation partielle, alors que l'ordre d'emission suffit. Ce test
 * verifie le rang, la borne du billet unique, et le depart entre deux billets
 * emis dans la meme milliseconde.</p>
 */
class TicketSeatRankTest {

    private final SpringTicketRepository tickets = mock(SpringTicketRepository.class);

    private final TicketIssuanceService service = new TicketIssuanceService(tickets,
            mock(SpringTicketOrderRepository.class), mock(SpringTicketHoldRepository.class),
            mock(QrTokenService.class), mock(OutboxService.class));

    private static TicketEntity ticket(UUID orderId, String serial) {
        TicketEntity ticket = new TicketEntity();
        ticket.setId(UUID.randomUUID());
        ticket.setOrderId(orderId);
        ticket.setSerialNumber(serial);
        ticket.setStatus(TicketStatus.VALID);
        return ticket;
    }

    @Test
    @DisplayName("Trois places, trois billets, chacun a son rang")
    void threeSeatsThreeRanks() {
        UUID order = UUID.randomUUID();
        TicketEntity first = ticket(order, "YM-0001");
        TicketEntity second = ticket(order, "YM-0002");
        TicketEntity third = ticket(order, "YM-0003");
        when(tickets.findByOrderIdOrderByCreatedAtAsc(order)).thenReturn(List.of(first, second, third));

        assertAll(
                () -> assertArrayEquals(new int[] { 1, 3 }, service.seatOf(first)),
                () -> assertArrayEquals(new int[] { 2, 3 }, service.seatOf(second)),
                () -> assertArrayEquals(new int[] { 3, 3 }, service.seatOf(third)));
    }

    /**
     * Le rang ne depend pas de l'ordre dans lequel le depot rend les lignes.
     *
     * <p>Les trois billets d'une meme commande sont crees dans la meme boucle,
     * donc souvent dans la meme milliseconde : {@code createdAt} ne les departage
     * pas toujours. Le numero de serie le fait, et il est unique.</p>
     */
    @Test
    @DisplayName("Le numéro de série départage deux émissions simultanées")
    void serialNumberBreaksTies() {
        UUID order = UUID.randomUUID();
        TicketEntity first = ticket(order, "YM-0001");
        TicketEntity second = ticket(order, "YM-0002");
        // Le depot les rend a l'envers : le rang doit rester le meme.
        when(tickets.findByOrderIdOrderByCreatedAtAsc(order)).thenReturn(List.of(second, first));

        assertAll(
                () -> assertArrayEquals(new int[] { 1, 2 }, service.seatOf(first)),
                () -> assertArrayEquals(new int[] { 2, 2 }, service.seatOf(second)));
    }

    @Test
    @DisplayName("Un billet seul n'affiche aucun rang")
    void aloneTicketHasNoRank() {
        UUID order = UUID.randomUUID();
        TicketEntity only = ticket(order, "YM-0001");
        when(tickets.findByOrderIdOrderByCreatedAtAsc(order)).thenReturn(List.of(only));

        // Zero des deux cotes : le controleur le traduit en nuls, et l'ecran
        // n'ecrit pas « Billet 1 sur 1 », qui serait du bruit.
        assertArrayEquals(new int[] { 0, 0 }, service.seatOf(only));
    }

    @Test
    @DisplayName("Un billet sans commande n'affiche aucun rang")
    void orphanTicketHasNoRank() {
        TicketEntity orphan = ticket(null, "YM-0001");
        orphan.setOrderId(null);

        assertArrayEquals(new int[] { 0, 0 }, service.seatOf(orphan));
    }

    private static void assertArrayEquals(int[] expected, int[] actual) {
        assertEquals(expected.length, actual.length);
        for (int index = 0; index < expected.length; index++) {
            assertEquals(expected[index], actual[index], "position " + index);
        }
    }
}
