package com.yeyamo_mobile.api.ticket_service.application;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.domain.model.TicketOrderStatus;
import com.yeyamo_mobile.api.ticket_service.infrastructure.crypto.QrTokenService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.outbox.OutboxService;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketHoldRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketOrderRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.SpringTicketRepository;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketHoldEntity;
import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.TicketOrderEntity;

/**
 * C.1 -- un billet n'est JAMAIS emis sans son QR.
 *
 * <p><strong>Ce que faisait le code.</strong> La boucle d'emission rattrapait
 * toute exception de la generation du QR, la journalisait et continuait :
 * « Continue - QR can be regenerated later if needed ». Le billet etait donc
 * enregistre VALID, la commande passait a ISSUED, et l'evenement « billets emis »
 * partait -- pour un billet sans aucune accreditation en base. C'est precisement
 * ce qui arrive quand la cle de signature manque (F3.3) : la generation leve
 * « No active signing key available », et l'acheteur repart avec un billet
 * impossible a presenter a l'entree.</p>
 *
 * <p>Les deux appelants sont transactionnels, donc laisser l'echec remonter
 * annule tout : commande gratuite entierement defaite, place rendue ; paiement
 * confirme redelivre par Kafka, donc reessaye.</p>
 */
class TicketIsNeverIssuedWithoutQrTest {

    private static final UUID ORDER = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID TYPE = UUID.fromString("55555555-5555-5555-5555-555555555555");

    private final SpringTicketRepository tickets = mock(SpringTicketRepository.class);
    private final SpringTicketOrderRepository orders = mock(SpringTicketOrderRepository.class);
    private final SpringTicketHoldRepository holds = mock(SpringTicketHoldRepository.class);
    private final QrTokenService qr = mock(QrTokenService.class);
    private final OutboxService outbox = mock(OutboxService.class);

    private final TicketIssuanceService service =
            new TicketIssuanceService(tickets, orders, holds, qr, outbox);

    private TicketOrderEntity order;

    @BeforeEach
    void setUp() {
        order = new TicketOrderEntity();
        order.setId(ORDER);
        order.setEventId("11111111-1111-1111-1111-111111111111");
        order.setPartnerId("partner-1");
        order.setUserId("user-1");
        order.setReference("YM-TEST-1");
        order.setPaymentStatus("CONFIRMED");
        order.setStatus(TicketOrderStatus.PAID);
        order.setTotalAmount(BigDecimal.ZERO);
        order.setCurrency("XAF");

        TicketHoldEntity hold = new TicketHoldEntity();
        hold.setId(UUID.randomUUID());
        hold.setOrderId(ORDER);
        hold.setTicketTypeId(TYPE);
        hold.setQuantity(3);

        when(orders.findById(ORDER)).thenReturn(Optional.of(order));
        when(holds.findByOrderId(ORDER)).thenReturn(Optional.of(hold));
        when(tickets.findByOrderIdOrderByCreatedAtAsc(ORDER)).thenReturn(List.of());
        when(tickets.save(any(TicketEntity.class))).thenAnswer(invocation -> {
            TicketEntity saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(UUID.randomUUID());
            }
            return saved;
        });
    }

    @Test
    @DisplayName("Quand le QR ne peut pas être signé, l'émission échoue au lieu de continuer")
    void issuanceFailsWhenTheQrCannotBeSigned() {
        when(qr.generateQrToken(any(TicketEntity.class)))
                .thenThrow(new IllegalStateException("No active signing key available"));

        TicketIssuanceService.QrGenerationFailedException failure = assertThrows(
                TicketIssuanceService.QrGenerationFailedException.class,
                () -> service.issueTickets(ORDER));

        assertAll(
                () -> assertNotNull(failure.getCause()),
                // Le message dit que RIEN n'a ete enregistre : une personne qui le
                // lit ne doit pas chercher un billet qui n'existe pas.
                () -> assertTrue(failure.getMessage().contains("Aucun billet n'a ete enregistre")),
                // Et il ne porte ni jeton, ni cle, ni porteur.
                () -> assertFalse(failure.getMessage().contains("user-1")));
    }

    @Test
    @DisplayName("Rien n'est publié et la commande ne passe pas à « émise »")
    void nothingIsPublishedAndTheOrderStaysUnissued() {
        when(qr.generateQrToken(any(TicketEntity.class)))
                .thenThrow(new IllegalStateException("No active signing key available"));

        assertThrows(TicketIssuanceService.QrGenerationFailedException.class,
                () -> service.issueTickets(ORDER));

        assertAll(
                () -> verify(outbox, never()).publishTicketsIssued(anyString(), anyString(), anyString(),
                        any(), any(), anyString(), any(), any()),
                () -> verify(orders, never()).save(any(TicketOrderEntity.class)),
                () -> assertTrue(order.getStatus() != TicketOrderStatus.ISSUED,
                        "la commande ne doit pas etre marquee emise"));
    }

    /**
     * L'échec survient AU PREMIER billet, pas après les trois.
     *
     * <p>Important : la transaction est annulée de toute façon, mais s'arrêter
     * tout de suite évite d'écrire trois lignes pour les défaire ensuite.</p>
     */
    @Test
    @DisplayName("L'émission s'arrête au premier billet en échec")
    void itStopsAtTheFirstFailure() {
        when(qr.generateQrToken(any(TicketEntity.class)))
                .thenThrow(new IllegalStateException("No active signing key available"));

        assertThrows(TicketIssuanceService.QrGenerationFailedException.class,
                () -> service.issueTickets(ORDER));

        verify(qr, times(1)).generateQrToken(any(TicketEntity.class));
        verify(tickets, times(1)).save(any(TicketEntity.class));
    }

    @Test
    @DisplayName("Le chemin nominal émet bien un billet par place, chacun avec son QR")
    void thehappyPathIssuesOneTicketPerSeat() {
        when(qr.generateQrToken(any(TicketEntity.class))).thenReturn("jeton");

        List<TicketEntity> issued = service.issueTickets(ORDER);

        assertAll(
                () -> assertTrue(issued.size() == 3, "trois places, trois billets"),
                () -> verify(qr, times(3)).generateQrToken(any(TicketEntity.class)),
                () -> assertTrue(order.getStatus() == TicketOrderStatus.ISSUED),
                () -> assertNotNull(order.getIssuedAt()));
    }

    /** Le commentaire qui autorisait le billet sans QR a disparu du code. */
    @Test
    @DisplayName("Plus aucune reprise silencieuse dans la boucle d'émission")
    void nosilentCatchRemains() throws Exception {
        String body = Files.readString(Path.of("src", "main", "java", "com", "yeyamo_mobile", "api",
                "ticket_service", "application", "TicketIssuanceService.java"), StandardCharsets.UTF_8);

        assertAll(
                () -> assertTrue(body.contains("throw new QrGenerationFailedException(orderId, failure)"),
                        "l'echec doit remonter"),
                () -> assertFalse(body.contains("QR can be regenerated later"),
                        "la reprise silencieuse ne doit plus exister"),
                () -> assertFalse(body.contains("catch (Exception e)"),
                        "plus de rattrapage large dans ce fichier"));
    }
}
