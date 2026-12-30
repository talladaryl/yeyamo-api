package com.yeyamo_mobile.api.ticket_service.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.ticket_service.infrastructure.persistence.*;

/**
 * T2-C 3 — Le parcours du billet gratuit, et ses refus.
 *
 * <p><strong>Le constat.</strong> La production ne compte AUCUN billet emis et
 * aucun scan : le parcours n'a jamais fonctionne de bout en bout. Les briques
 * existaient pourtant -- reservation, commande, emission -- mais chacun de leurs
 * refus sortait en 400 ou en 500, sans code exploitable : une categorie epuisee
 * rendait 500 ({@code InsufficientInventoryException} non mappe), le maximum par
 * personne rendait 400 sans dire la limite, et RIEN dans toute la chaine ne
 * regardait la date de fin de l'evenement.</p>
 *
 * <p><strong>Ce qui etait deja sur.</strong> Le decompte des places :
 * {@code findByIdForUpdate} pose un verrou pessimiste
 * ({@code LockModeType.PESSIMISTIC_WRITE}, donc {@code SELECT ... FOR UPDATE})
 * sur le type de billet AVANT {@code canReserve} puis {@code reserve}, le tout
 * dans une seule transaction. Deux demandes concurrentes pour la derniere place
 * ne peuvent pas reussir toutes les deux -- la seconde attend le verrou, relit la
 * quantite reservee mise a jour, et se voit refuser.</p>
 */
class FreeTicketJourneyTest {

    private final SpringTicketHoldRepository holds = mock(SpringTicketHoldRepository.class);
    private final SpringTicketTypeRepository types = mock(SpringTicketTypeRepository.class);
    private final SpringTicketSaleConfigurationRepository configs =
            mock(SpringTicketSaleConfigurationRepository.class);
    private final SpringTicketRepository tickets = mock(SpringTicketRepository.class);
    private final EventDetailsClient events = mock(EventDetailsClient.class);

    private final UUID typeId = UUID.randomUUID();
    private final UUID configurationId = UUID.randomUUID();
    private static final String EVENT = "88266aca-b596-4c4e-ab3e-b913aeadd4c0";
    private static final String BUYER = "buyer-1";

    private InventoryService service;
    private TicketTypeEntity type;
    private TicketSaleConfigurationEntity configuration;

    @BeforeEach
    void setUp() {
        service = new InventoryService(holds, types, configs, tickets, 15);
        service.setEventDetails(events);

        type = new TicketTypeEntity();
        type.setId(typeId);
        type.setSaleConfigurationId(configurationId);
        type.setStatus("ACTIVE");
        type.setPrice(BigDecimal.ZERO);
        type.setQuantityTotal(500);
        type.setQuantityReserved(0);
        type.setQuantitySold(0);

        configuration = new TicketSaleConfigurationEntity();
        configuration.setId(configurationId);
        configuration.setEventId(EVENT);
        configuration.setPartnerId("partner-1");
        configuration.setStatus("ACTIVE");
        configuration.setCurrency("XAF");
        configuration.setMaxTicketsPerBuyer(10);
        configuration.setSalesStartAt(Instant.now().minus(1, ChronoUnit.DAYS));
        configuration.setSalesEndAt(Instant.now().plus(5, ChronoUnit.DAYS));

        when(holds.findByUserIdAndIdempotencyKey(eq(BUYER), any())).thenReturn(Optional.empty());
        when(types.findByIdForUpdate(typeId)).thenReturn(Optional.of(type));
        when(configs.findById(configurationId)).thenReturn(Optional.of(configuration));
        when(holds.sumReservedByUserAndEvent(eq(BUYER), eq(EVENT), any())).thenReturn(0L);
        when(tickets.countOwnedTicketsForEvent(BUYER, EVENT)).thenReturn(0L);
        when(holds.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        openEvent();
    }

    private void openEvent() {
        when(events.require(EVENT)).thenReturn(new EventDetailsClient.EventDetails(
                UUID.fromString(EVENT), 500, "partner-1", "owner-1",
                Instant.now().plus(4, ChronoUnit.DAYS), Instant.now().plus(5, ChronoUnit.DAYS),
                "CM", "Concert", UUID.randomUUID(), null, null, null));
    }

    private TicketHoldEntity hold(int quantity, String key) {
        return service.createHold(new InventoryService.CreateHoldRequest(BUYER, EVENT, typeId, quantity, key));
    }

    /** Un billet gratuit : la place est reservee, rien d'autre. */
    @Test
    void oneFreeTicketReservesOnePlace() {
        TicketHoldEntity reserved = hold(1, "key-1");

        assertThat(reserved.getQuantity()).isEqualTo(1);
        assertThat(type.getQuantityReserved()).isEqualTo(1);
        assertThat(type.getAvailableQuantity()).isEqualTo(499);
    }

    /** Plusieurs billets d'un coup, dans la limite du maximum par personne. */
    @Test
    void severalFreeTicketsReserveAsMany() {
        hold(4, "key-n");

        assertThat(type.getQuantityReserved()).isEqualTo(4);
    }

    /** Epuise : 409 {@code TICKETS_SOLD_OUT}, et aucune place consommee. */
    @Test
    void aSoldOutCategoryIsRefused() {
        type.setQuantitySold(500);

        assertThatThrownBy(() -> hold(1, "key-sold-out"))
                .isInstanceOf(InventoryService.InsufficientInventoryException.class);
        assertThat(type.getQuantityReserved()).isZero();
        verify(holds, never()).save(any());
    }

    /** Demander plus qu'il ne reste est refuse de la meme facon. */
    @Test
    void askingForMoreThanRemainsIsRefused() {
        type.setQuantitySold(498);

        assertThatThrownBy(() -> hold(3, "key-too-many"))
                .isInstanceOf(InventoryService.InsufficientInventoryException.class);
        assertThat(type.getQuantityReserved()).isZero();
    }

    /** Le maximum par personne, avec sa valeur rendue a l'ecran. */
    @Test
    void theMaximumPerPersonIsEnforcedAndNamed() {
        when(tickets.countOwnedTicketsForEvent(BUYER, EVENT)).thenReturn(10L);

        assertThatThrownBy(() -> hold(1, "key-max"))
                .isInstanceOf(InventoryService.MaxTicketsPerBuyerException.class)
                .satisfies(failure -> {
                    var typed = (InventoryService.MaxTicketsPerBuyerException) failure;
                    assertThat(typed.getMaximum()).isEqualTo(10);
                    assertThat(typed.getAlreadyHeld()).isEqualTo(10);
                });
        assertThat(type.getQuantityReserved()).isZero();
    }

    /** Les billets deja detenus comptent, pas seulement les reservations. */
    @Test
    void ticketsAlreadyOwnedCountTowardsTheMaximum() {
        when(tickets.countOwnedTicketsForEvent(BUYER, EVENT)).thenReturn(8L);
        when(holds.sumReservedByUserAndEvent(eq(BUYER), eq(EVENT), any())).thenReturn(1L);

        assertThatThrownBy(() -> hold(2, "key-mix"))
                .isInstanceOf(InventoryService.MaxTicketsPerBuyerException.class);
        // 8 + 1 + 1 = 10 : la derniere unite passe encore.
        assertThat(hold(1, "key-mix-ok").getQuantity()).isEqualTo(1);
    }

    /** Evenement termine : 409 {@code EVENT_CLOSED}, avant toute ecriture. */
    @Test
    void aClosedEventIssuesNoTicket() {
        Instant ended = Instant.now().minus(2, ChronoUnit.DAYS);
        when(events.require(EVENT)).thenReturn(new EventDetailsClient.EventDetails(
                UUID.fromString(EVENT), 500, "partner-1", "owner-1",
                Instant.now().minus(3, ChronoUnit.DAYS), ended,
                "CM", "Concert", UUID.randomUUID(), null, null, null));

        assertThatThrownBy(() -> hold(1, "key-closed"))
                .isInstanceOf(InventoryService.EventClosedException.class)
                .satisfies(failure ->
                        assertThat(((InventoryService.EventClosedException) failure).getClosedAt()).isEqualTo(ended));
        assertThat(type.getQuantityReserved()).isZero();
        verify(holds, never()).save(any());
    }

    /**
     * event-service muet : on refuse, on n'emet pas.
     *
     * <p>Sans reponse, on ne peut pas affirmer que l'evenement est encore
     * ouvert. Emettre un billet pour un evenement peut-etre termine serait pire
     * que de faire attendre : le refus est 503, pas un billet.</p>
     */
    @Test
    void aMuteEventServiceRefusesInsteadOfIssuing() {
        when(events.require(EVENT)).thenThrow(new EventDetailsClient.DependencyUnavailableException());

        assertThatThrownBy(() -> hold(1, "key-mute"))
                .isInstanceOf(EventDetailsClient.DependencyUnavailableException.class);
        assertThat(type.getQuantityReserved()).isZero();
    }

    /** La verification de fermeture passe AVANT le maximum et avant le stock. */
    @Test
    void theClosedCheckComesFirst() {
        String source = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/application/InventoryService.java"));
        int closed = source.indexOf("requireOpenEvent(request.eventId());");
        int maximum = source.indexOf("MaxTicketsPerBuyerException(");
        int stock = source.indexOf("canReserve(request.quantity())");
        assertThat(closed).isGreaterThan(0);
        assertThat(closed).isLessThan(maximum);
        assertThat(maximum).isLessThan(stock);
    }

    /**
     * Le decompte est protege par un verrou pessimiste, pas par un espoir.
     *
     * <p>Deux demandes concurrentes pour la derniere place ne peuvent pas
     * reussir toutes les deux : la seconde attend le {@code SELECT ... FOR
     * UPDATE}, relit la quantite reservee mise a jour, et {@code canReserve}
     * la refuse. Le test lit le verrou et l'ordre des trois operations dans la
     * meme transaction, qui est ce qui porte la garantie.</p>
     */
    @Test
    void theLastPlaceCannotBeTakenTwice() {
        String repository = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/infrastructure/persistence/SpringTicketTypeRepository.java"));
        assertThat(repository).contains("@Lock(LockModeType.PESSIMISTIC_WRITE)");
        assertThat(repository).contains("findByIdForUpdate");

        String source = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/application/InventoryService.java"));
        String createHold = method(source, "public TicketHoldEntity createHold(CreateHoldRequest request) {");
        assertThat(createHold).contains("findByIdForUpdate(request.ticketTypeId())");
        assertThat(createHold.indexOf("findByIdForUpdate"))
                .isLessThan(createHold.indexOf("canReserve(request.quantity())"));
        assertThat(createHold.indexOf("canReserve(request.quantity())"))
                .isLessThan(createHold.indexOf("ticketType.reserve(request.quantity())"));
        // Et la methode est bien transactionnelle, sinon le verrou ne tient pas.
        assertThat(source.substring(0, source.indexOf("public TicketHoldEntity createHold")))
                .endsWith("@Transactional\n    ");

        // La logique du refus, elle, se verifie directement.
        type.setQuantitySold(499);
        assertThat(type.canReserve(1)).isTrue();
        type.reserve(1);
        assertThat(type.canReserve(1)).isFalse();
    }

    /** Un total nul ne demande aucun moyen de paiement : la regle est ecrite une fois. */
    @Test
    void aZeroTotalAsksForNoPaymentDetails() {
        String orders = read(Path.of(
                "src/main/java/com/yeyamo_mobile/api/ticket_service/application/OrderService.java"));
        assertThat(orders).contains("boolean free = total.signum() == 0;");
        assertThat(orders).contains("String operator = free ? null : validatedOperator(request.operator());");
        assertThat(orders).contains("String phoneNumber = free ? null : validatedPhoneNumber(request.phoneNumber());");
        // Et aucune demande de paiement n'est publiee pour un billet gratuit : le
        // chemin gratuit rend AVANT publishPaymentRequested.
        String createOrder = method(orders, "public TicketOrderEntity createOrder(CreateOrderRequest request) {");
        assertThat(createOrder.indexOf("issuanceService.issueTickets(order.getId());"))
                .isLessThan(createOrder.indexOf("publishPaymentRequested("));
        assertThat(createOrder).contains("return orderRepository.findById(order.getId()).orElse(order);");
    }

    private String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertThat(start).as("methode introuvable : " + signature).isGreaterThan(-1);
        int depth = 0;
        for (int i = source.indexOf('{', start); i < source.length(); i++) {
            if (source.charAt(i) == '{') depth++;
            if (source.charAt(i) == '}' && --depth == 0) return source.substring(start, i + 1);
        }
        throw new IllegalStateException("corps non termine");
    }

    private String read(Path relative) {
        try {
            return Files.readString(relative, StandardCharsets.UTF_8);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("fichier introuvable : " + relative, exception);
        }
    }
}
