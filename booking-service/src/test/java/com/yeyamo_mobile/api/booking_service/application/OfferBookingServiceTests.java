package com.yeyamo_mobile.api.booking_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.booking_service.application.port.BookingOutboxPort;
import com.yeyamo_mobile.api.booking_service.domain.ActivityType;
import com.yeyamo_mobile.api.booking_service.domain.BookingException;
import com.yeyamo_mobile.api.booking_service.domain.BookingStatus;
import com.yeyamo_mobile.api.booking_service.domain.CancellationWindow;
import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.domain.PaymentStatus;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingHistoryRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.security.BookingQrTokenService;

/**
 * L'annulation selon le délai, le contrôle à l'entrée, et la présence.
 *
 * <p>Chacun des six cas d'annulation du cahier des charges a son test, et chacun lit
 * la <strong>copie</strong> des conditions portée par la réservation — pas l'offre, qui
 * peut avoir changé depuis.</p>
 */
class OfferBookingServiceTests {

    private static final UUID PARTNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final String OWNER = "owner-1";
    private static final String CUSTOMER = "customer-1";
    /** Trente-deux octets : la longueur minimale exigée par le service. */
    private static final String SECRET = "secret-de-test-pour-les-qr-de-p5!!";

    private final BookingRepository bookings = mock(BookingRepository.class);
    private final ActivitySlotRepository slots = mock(ActivitySlotRepository.class);
    private final BookableOfferRepository offers = mock(BookableOfferRepository.class);
    private final BookingHistoryRepository history = mock(BookingHistoryRepository.class);
    private final BookingOutboxPort outbox = mock(BookingOutboxPort.class);
    private final BookingQrTokenService tokens = new BookingQrTokenService(SECRET);
    private final com.yeyamo_mobile.api.booking_service.infrastructure.client.ParticipantIdentityResolver
            identities = mock(
            com.yeyamo_mobile.api.booking_service.infrastructure.client.ParticipantIdentityResolver.class);

    private OfferBookingService service;

    @BeforeEach
    void setUp() {
        service = new OfferBookingService(bookings, slots, offers, history, outbox, tokens, identities);
        when(bookings.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(slots.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    // --------------------------------------------------------------- montants

    @Test
    @DisplayName("Le montant d'une activité est le prix total, celui d'une table l'acompte")
    void amountDueFollowsTheOffer() {
        BookableOfferEntity activity = offer(OfferKind.ACTIVITY, new BigDecimal("2500"), null);
        ActivitySlotEntity activitySlot = slot(activity);
        when(offers.findById(activity.getId())).thenReturn(Optional.of(activity));
        assertEquals(new BigDecimal("5000.00"), service.amountDue(activitySlot, 2));

        BookableOfferEntity table = offer(OfferKind.TABLE, new BigDecimal("7500"), 20);
        ActivitySlotEntity tableSlot = slot(table);
        when(offers.findById(table.getId())).thenReturn(Optional.of(table));
        assertEquals(new BigDecimal("3000.00"), service.amountDue(tableSlot, 2));
    }

    @Test
    @DisplayName("Un créneau sans offre garde le prix du créneau : rien ne change pour l'existant")
    void slotWithoutOfferKeepsItsPrice() {
        ActivitySlotEntity legacy = ActivitySlotEntity.create("activite-libre", OWNER,
                Instant.now().plusSeconds(86_400), Instant.now().plusSeconds(93_600), 10,
                new BigDecimal("1000.00"), "XAF");

        assertEquals(new BigDecimal("3000.00"), service.amountDue(legacy, 3));
    }

    // -------------------------------------------------------------------- QR

    @Test
    @DisplayName("Le QR d'une réservation confirmée est signé, et un jeton modifié est rejeté")
    void qrTokenIsSignedAndTamperProof() {
        BookingEntity booking = confirmed(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 2, true);
        when(bookings.findDetailedById(booking.getId())).thenReturn(Optional.of(booking));

        String token = service.qrToken(booking.getId(), CUSTOMER);

        assertTrue(token.startsWith(BookingQrTokenService.PREFIX));
        assertEquals(booking.getId(), tokens.read(token).orElseThrow().bookingId());
        // Un seul caractere change, et le jeton ne vaut plus rien.
        String tampered = token.substring(0, token.length() - 1)
                + (token.endsWith("A") ? "B" : "A");
        assertTrue(tokens.read(tampered).isEmpty());
    }

    @Test
    @DisplayName("Le QR d'une réservation d'un autre compte est refusé")
    void qrOfSomeoneElseIsForbidden() {
        BookingEntity booking = confirmed(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 2, true);
        when(bookings.findDetailedById(booking.getId())).thenReturn(Optional.of(booking));

        assertEquals("BOOKING_FORBIDDEN", assertThrows(BookingException.class,
                () -> service.qrToken(booking.getId(), "someone-else")).code());
    }

    @Test
    @DisplayName("Sans secret configuré, aucun QR n'est émis : un QR non vérifiable ne vaut rien")
    void withoutSecretNoQrIsIssued() {
        OfferBookingService unconfigured = new OfferBookingService(bookings, slots, offers, history, outbox,
                new BookingQrTokenService(""), identities);
        BookingEntity booking = confirmed(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 2, true);
        when(bookings.findDetailedById(booking.getId())).thenReturn(Optional.of(booking));

        BookingException refused = assertThrows(BookingException.class,
                () -> unconfigured.qrToken(booking.getId(), CUSTOMER));
        assertEquals("DEPENDENCY_UNAVAILABLE", refused.code());
        assertEquals(503, refused.status());
    }

    // ------------------------------------------------------ contrôle à l'entrée

    @Test
    @DisplayName("Un premier scan contrôle la réservation, un second dit « déjà contrôlé »")
    void firstScanChecksInSecondSaysAlready() {
        BookingEntity booking = confirmed(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 2, true);
        when(bookings.findDetailedById(booking.getId())).thenReturn(Optional.of(booking));
        when(bookings.findLocked(booking.getId())).thenReturn(Optional.of(booking));
        when(slots.findById(booking.getSlot().getId())).thenReturn(Optional.of(booking.getSlot()));
        String token = service.qrToken(booking.getId(), CUSTOMER);

        var first = service.checkIn(token, booking.getSlot().getId(), OWNER, "c1");
        assertEquals("CHECKED_IN", first.result());
        assertEquals(BookingStatus.CHECKED_IN, booking.getStatus());
        assertNotNull(first.checkedInAt());

        var second = service.checkIn(token, booking.getSlot().getId(), OWNER, "c1");
        assertEquals("ALREADY_CHECKED_IN", second.result());
    }

    @Test
    @DisplayName("Un scan sur le mauvais créneau, par un autre partenaire, ou illisible")
    void scanRefusals() {
        BookingEntity booking = confirmed(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 2, true);
        when(bookings.findDetailedById(booking.getId())).thenReturn(Optional.of(booking));
        when(bookings.findLocked(booking.getId())).thenReturn(Optional.of(booking));
        when(slots.findById(booking.getSlot().getId())).thenReturn(Optional.of(booking.getSlot()));
        String token = service.qrToken(booking.getId(), CUSTOMER);

        assertEquals("WRONG_SLOT", service.checkIn(token, UUID.randomUUID(), OWNER, "c1").result());
        assertEquals("ACCESS_DENIED", service.checkIn(token, booking.getSlot().getId(), "owner-2", "c1").result());
        assertEquals("INVALID", service.checkIn("YYB1.nimporte.quoi", null, OWNER, "c1").result());
        // Un billet d'evenement n'est pas une reservation : prefixe different.
        assertEquals("INVALID", service.checkIn("eyJhbGciOiJSUzI1NiJ9.abc.def", null, OWNER, "c1").result());
    }

    @Test
    @DisplayName("Une réservation non confirmée n'est pas contrôlable")
    void unconfirmedBookingIsNotCheckedIn() {
        BookingEntity booking = booking(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 2, true);
        when(bookings.findLocked(booking.getId())).thenReturn(Optional.of(booking));
        when(slots.findById(booking.getSlot().getId())).thenReturn(Optional.of(booking.getSlot()));
        String token = tokens.issue(booking.getId(), booking.getSlot().getId());

        assertEquals("NOT_CONFIRMED", service.checkIn(token, null, OWNER, "c1").result());
    }

    // ----------------------------------------------------- annulation, 6 cas

    @Test
    @DisplayName("Cas 1 — gratuite avant le début : annulée, place rendue")
    void freeBookingIsCancelledBeforeStart() {
        BookingEntity booking = confirmed(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 2, false);
        prepareCancel(booking);

        var outcome = service.cancel(booking.getId(), CUSTOMER, "changement d'avis", "c1");

        assertEquals(BookingStatus.CANCELLED, outcome.status());
        assertFalse(outcome.refundDue());
        assertEquals(0, outcome.amountRetained().signum());
        assertEquals(0, booking.getSlot().getReservedCount());
    }

    @Test
    @DisplayName("Cas 2 — payée dans le délai : annulée, remboursement intégral dû et demandé")
    void paidInTimeAsksForAFullRefund() {
        BookingEntity booking = confirmed(OfferKind.ACTIVITY, CancellationWindow.HOURS_2, 2, true);
        prepareCancel(booking);

        var outcome = service.cancel(booking.getId(), CUSTOMER, "changement d'avis", "c1");

        assertEquals(BookingStatus.CANCELLED, outcome.status());
        assertTrue(outcome.refundDue());
        // L'etat de paiement dit « a rembourser a la main », et se filtre dans la console.
        assertEquals(PaymentStatus.REFUND_REQUESTED, outcome.paymentStatus());
        assertEquals(booking.getTotalAmount(), outcome.refundAmount());
        assertEquals(0, outcome.amountRetained().signum());

        ArgumentCaptor<Map<String, Object>> payload = captor();
        verify(outbox).append(eq("booking.events"), eq("booking.refund_required"), anyString(), eq("c1"),
                payload.capture());
        assertEquals("CUSTOMER_CANCELLATION_IN_TIME", payload.getValue().get("reason"));
        // Aucun appel au fournisseur de paiement : le remboursement est manuel en V1.
        verify(outbox, never()).append(eq("payment.commands"), anyString(), anyString(), anyString(), anyMap());
    }

    @Test
    @DisplayName("Cas 3 — activité payée hors délai : impossible")
    void paidActivityOutOfTimeCannotBeCancelled() {
        BookingEntity booking = confirmedStartingIn(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 3600, true);
        prepareCancel(booking);

        BookingException refused = assertThrows(BookingException.class,
                () -> service.cancel(booking.getId(), CUSTOMER, "trop tard", "c1"));
        assertEquals("BOOKING_CANCELLATION_CLOSED", refused.code());
        assertEquals(409, refused.status());
        assertEquals(BookingStatus.CONFIRMED, booking.getStatus());
    }

    @Test
    @DisplayName("Cas 4 — table payée hors délai, avant la tolérance : acompte gardé, place rendue")
    void paidTableOutOfTimeKeepsTheDeposit() {
        BookingEntity booking = confirmedStartingIn(OfferKind.TABLE, CancellationWindow.HOURS_2, 1800, true);
        prepareCancel(booking);

        var outcome = service.cancel(booking.getId(), CUSTOMER, "empeche", "c1");

        assertEquals(BookingStatus.CANCELLED_LATE, outcome.status());
        assertFalse(outcome.refundDue());
        assertEquals(booking.getTotalAmount(), outcome.amountRetained());
        // L'etat de paiement ne change pas : l'argent est encaisse et le reste.
        assertEquals(PaymentStatus.AUTHORIZED, outcome.paymentStatus());
        assertEquals(0, booking.getSlot().getReservedCount());
        verify(outbox, never()).append(eq("booking.events"), eq("booking.refund_required"), anyString(),
                anyString(), anyMap());
    }

    @Test
    @DisplayName("Cas 5 — après la tolérance d'une table : impossible")
    void tableAfterToleranceCannotBeCancelled() {
        BookingEntity booking = confirmedStartingIn(OfferKind.TABLE, CancellationWindow.HOURS_2, -3600, true);
        prepareCancel(booking);

        assertEquals("BOOKING_CANCELLATION_CLOSED", assertThrows(BookingException.class,
                () -> service.cancel(booking.getId(), CUSTOMER, "trop tard", "c1")).code());
    }

    @Test
    @DisplayName("Cas 6 — gratuite après le début : impossible")
    void freeBookingAfterStartCannotBeCancelled() {
        BookingEntity booking = confirmedStartingIn(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, -60, false);
        prepareCancel(booking);

        assertEquals("BOOKING_CANCELLATION_CLOSED", assertThrows(BookingException.class,
                () -> service.cancel(booking.getId(), CUSTOMER, "trop tard", "c1")).code());
    }

    @Test
    @DisplayName("Une réservation déjà annulée ne s'annule pas deux fois")
    void cancelIsNotRepeatable() {
        BookingEntity booking = confirmed(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 2, false);
        prepareCancel(booking);
        service.cancel(booking.getId(), CUSTOMER, "changement d'avis", "c1");

        assertEquals("BOOKING_CANCELLATION_CLOSED", assertThrows(BookingException.class,
                () -> service.cancel(booking.getId(), CUSTOMER, "encore", "c1")).code());
    }

    @Test
    @DisplayName("L'annulation d'une réservation d'autrui est refusée")
    void cancellingSomeoneElsesBookingIsForbidden() {
        BookingEntity booking = confirmed(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 2, false);
        prepareCancel(booking);

        assertEquals("BOOKING_FORBIDDEN", assertThrows(BookingException.class,
                () -> service.cancel(booking.getId(), "someone-else", "x", "c1")).code());
    }

    @Test
    @DisplayName("Les conditions copiées font foi : modifier l'offre ensuite ne change rien")
    void copiedConditionsWin() {
        // Reservation faite avec 2 heures de delai, sur un creneau dans 3 heures.
        BookingEntity booking = confirmedStartingIn(OfferKind.TABLE, CancellationWindow.HOURS_2, 10_800, true);
        prepareCancel(booking);
        // Le partenaire durcit son offre a 48 heures apres la reservation.
        BookableOfferEntity offer = offer(OfferKind.TABLE, new BigDecimal("7500"), 20);
        offer.applyRules(CancellationWindow.HOURS_48, 30, 10);
        when(offers.findById(any())).thenReturn(Optional.of(offer));

        // La reservation garde ses 2 heures : elle est donc dans le delai.
        var outcome = service.cancel(booking.getId(), CUSTOMER, "changement d'avis", "c1");
        assertTrue(outcome.refundDue());
    }

    // ----------------------------------------------------- retard et présence

    @Test
    @DisplayName("« Absent » est refusé avant la fin de la tolérance, permis après")
    void noShowNeedsTheToleranceToElapse() {
        BookingEntity tooEarly = confirmedStartingIn(OfferKind.TABLE, CancellationWindow.HOURS_2, -600, true);
        when(bookings.findLocked(tooEarly.getId())).thenReturn(Optional.of(tooEarly));

        BookingException refused = assertThrows(BookingException.class,
                () -> service.markAttendance(tooEarly.getId(), "NO_SHOW", OWNER, "c1"));
        assertEquals("BOOKING_NO_SHOW_TOO_EARLY", refused.code());
        assertEquals(409, refused.status());
        assertNotNull(refused.details().get("allowedFrom"));

        // Trente-cinq minutes de retard, pour une tolerance de trente.
        BookingEntity late = confirmedStartingIn(OfferKind.TABLE, CancellationWindow.HOURS_2, -2100, true);
        when(bookings.findLocked(late.getId())).thenReturn(Optional.of(late));

        var view = service.markAttendance(late.getId(), "NO_SHOW", OWNER, "c1");
        assertEquals(BookingStatus.NO_SHOW, view.status());
        // Le montant reste acquis au partenaire, sans demande de remboursement.
        assertEquals(late.getTotalAmount(), view.amountRetained());
        verify(outbox, never()).append(eq("booking.events"), eq("booking.refund_required"), anyString(),
                anyString(), anyMap());
    }

    @Test
    @DisplayName("« Présent » est permis à partir de deux heures avant le début")
    void presentOpensTwoHoursBefore() {
        BookingEntity tooEarly = confirmedStartingIn(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 10_800, true);
        when(bookings.findLocked(tooEarly.getId())).thenReturn(Optional.of(tooEarly));
        assertEquals("BOOKING_ATTENDANCE_TOO_EARLY", assertThrows(BookingException.class,
                () -> service.markAttendance(tooEarly.getId(), "PRESENT", OWNER, "c1")).code());

        BookingEntity soon = confirmedStartingIn(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 3600, true);
        when(bookings.findLocked(soon.getId())).thenReturn(Optional.of(soon));
        assertEquals(BookingStatus.CHECKED_IN,
                service.markAttendance(soon.getId(), "PRESENT", OWNER, "c1").status());
    }

    @Test
    @DisplayName("La présence d'une réservation d'un autre partenaire est refusée")
    void attendanceOfAnotherPartnerIsForbidden() {
        BookingEntity booking = confirmedStartingIn(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 3600, true);
        when(bookings.findLocked(booking.getId())).thenReturn(Optional.of(booking));

        assertEquals("BOOKING_FORBIDDEN", assertThrows(BookingException.class,
                () -> service.markAttendance(booking.getId(), "PRESENT", "owner-2", "c1")).code());
    }

    @Test
    @DisplayName("La liste des participants dit si « Absent » est déjà possible")
    void participantsCarryTheNoShowWindow() {
        BookableOfferEntity offer = offer(OfferKind.TABLE, new BigDecimal("7500"), 20);
        ActivitySlotEntity slot = slotStartingIn(offer, -2100);
        when(slots.findById(slot.getId())).thenReturn(Optional.of(slot));
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));
        BookingEntity booking = BookingEntity.pendingForOffer("YY-1", CUSTOMER, slot, 2,
                new BigDecimal("3000.00"), offer.getId(), OfferKind.TABLE, offer.getUnitPrice(), 20,
                CancellationWindow.HOURS_2, 30, "mtn", "+237690123456", "CM");
        booking.confirm();
        when(bookings.findBySlot(slot.getId())).thenReturn(List.of(booking));
        when(identities.displayNames(any(), eq("Bearer jeton")))
                .thenReturn(Map.of(CUSTOMER, "Awa Mbarga"));

        var participants = service.participants(slot.getId(), OWNER, "Bearer jeton");

        assertEquals(1, participants.size());
        assertEquals(2, participants.get(0).partySize());
        // Un nom, jamais l'identifiant du compte.
        assertEquals("Awa Mbarga", participants.get(0).displayName());
        assertEquals(new BigDecimal("3000.00"), participants.get(0).amountPaid());
        assertTrue(participants.get(0).noShowAllowed());
    }

    @Test
    @DisplayName("Les participants d'un créneau d'un autre partenaire ne sont pas lisibles")
    void participantsOfAnotherPartnerAreForbidden() {
        BookableOfferEntity offer = offer(OfferKind.ACTIVITY, new BigDecimal("2500"), null);
        ActivitySlotEntity slot = slot(offer);
        when(slots.findById(slot.getId())).thenReturn(Optional.of(slot));

        assertEquals("BOOKING_FORBIDDEN", assertThrows(BookingException.class,
                () -> service.participants(slot.getId(), "owner-2", "Bearer jeton")).code());
    }

    // --------------------------------------------------------------- outils

    @SuppressWarnings("unchecked")
    // ------------------------------- G4 R76 : ce que la charge utile doit porter

    @Test
    @DisplayName("L'annulation porte le proprietaire, l'effectif et le montant")
    void cancellationCarriesTheOwnerThePartySizeAndTheAmount() {
        /*
         * HOURS_2, et non HOURS_48 : le creneau commence dans vingt-quatre
         * heures, donc une fenetre de quarante-huit heures serait DEJA fermee et
         * l'annulation refusee. C'est la meme fenetre que le cas 2 ci-dessus.
         */
        BookingEntity booking = confirmed(OfferKind.ACTIVITY, CancellationWindow.HOURS_2, 3, true);
        prepareCancel(booking);

        service.cancel(booking.getId(), CUSTOMER, "changement d'avis", "c1");

        ArgumentCaptor<Map<String, Object>> payload = captor();
        verify(outbox).append(eq("booking.events"), eq("booking.cancelled"), anyString(), eq("c1"),
                payload.capture());
        Map<String, Object> cancelled = payload.getValue();
        /*
         * Sans `quantity` ni `amount`, analytics-service ne pouvait defaire que
         * UNE personne et ZERO franc : une reservation de trois personnes a
         * 2 500 FCFA laissait deux personnes et la totalite du montant sur le
         * tableau de bord du partenaire. L'asymetrie produisait un chiffre FAUX,
         * ce qui est pire qu'un chiffre vide.
         */
        assertEquals(OWNER, cancelled.get("ownerUserId"), "le proprietaire du creneau");
        assertEquals(3, cancelled.get("quantity"), "l'effectif rendu");
        assertEquals(booking.getTotalAmount(), cancelled.get("amount"), "le montant rendu");
        assertNotNull(cancelled.get("amountRetained"),
                "et ce qui reste du, qui distingue une annulation tardive");
    }

    @Test
    @DisplayName("Le controle d'entree porte le proprietaire et l'effectif")
    void checkInCarriesTheOwnerAndThePartySize() {
        BookingEntity booking = confirmed(OfferKind.ACTIVITY, CancellationWindow.HOURS_48, 3, true);
        when(bookings.findDetailedById(booking.getId())).thenReturn(Optional.of(booking));
        when(bookings.findLocked(booking.getId())).thenReturn(Optional.of(booking));
        when(slots.findById(booking.getSlot().getId())).thenReturn(Optional.of(booking.getSlot()));
        String token = service.qrToken(booking.getId(), CUSTOMER);

        service.checkIn(token, booking.getSlot().getId(), OWNER, "c1");

        ArgumentCaptor<Map<String, Object>> payload = captor();
        verify(outbox).append(eq("booking.events"), eq("booking.checked_in"), anyString(), eq("c1"),
                payload.capture());
        Map<String, Object> entered = payload.getValue();
        // Sans ceux-ci, « entrees scannees » ne pouvait etre rattache a personne.
        assertEquals(OWNER, entered.get("ownerUserId"), "le proprietaire du creneau");
        assertEquals(3, entered.get("quantity"), "l'effectif entre");
    }

    private static ArgumentCaptor<Map<String, Object>> captor() {
        return ArgumentCaptor.forClass(Map.class);
    }

    private void prepareCancel(BookingEntity booking) {
        when(bookings.findLocked(booking.getId())).thenReturn(Optional.of(booking));
        when(slots.findLocked(booking.getSlot().getId())).thenReturn(Optional.of(booking.getSlot()));
    }

    private static BookableOfferEntity offer(OfferKind kind, BigDecimal price, Integer depositRate) {
        return BookableOfferEntity.draft(PARTNER, OWNER, kind, "Offre de test", null, price, depositRate,
                null, null, null, "XAF", "CM");
    }

    private static ActivitySlotEntity slot(BookableOfferEntity offer) {
        return slotStartingIn(offer, 86_400);
    }

    /**
     * Un créneau qui commence dans {@code seconds} secondes (négatif : déjà commencé).
     *
     * <p>Il est construit avec un début futur — {@code create} et {@code reserve}
     * l'exigent, et c'est bien la règle à la création — puis déplacé à l'horaire voulu
     * par {@link #moveStartTo}. C'est ainsi qu'on peut éprouver une annulation tardive
     * sans attendre la vraie heure.</p>
     */
    private static ActivitySlotEntity slotStartingIn(BookableOfferEntity offer, long seconds) {
        ActivitySlotEntity slot = ActivitySlotEntity.create(offer.getId().toString(), ActivityType.ACTIVITY,
                OWNER, Instant.now().plusSeconds(86_400), Instant.now().plusSeconds(93_600), 10,
                offer.getUnitPrice().signum() > 0, offer.getUnitPrice(), "XAF", "CM", null);
        slot.attachOffer(offer.getId());
        if (seconds != 86_400) {
            moveStartTo(slot, Instant.now().plusSeconds(seconds));
        }
        return slot;
    }

    /** Pose l'horaire voulu sur un créneau déjà construit, par réflexion. */
    private static void moveStartTo(ActivitySlotEntity slot, Instant start) {
        try {
            var field = ActivitySlotEntity.class.getDeclaredField("startsAt");
            field.setAccessible(true);
            field.set(slot, start);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private BookingEntity booking(OfferKind kind, CancellationWindow window, int partySize, boolean paid) {
        return bookingStartingIn(kind, window, 86_400, partySize, paid);
    }

    private BookingEntity confirmed(OfferKind kind, CancellationWindow window, int partySize, boolean paid) {
        BookingEntity booking = booking(kind, window, partySize, paid);
        booking.confirm();
        return booking;
    }

    private BookingEntity confirmedStartingIn(OfferKind kind, CancellationWindow window, long seconds,
            boolean paid) {
        BookingEntity booking = bookingStartingIn(kind, window, seconds, 2, paid);
        booking.confirm();
        return booking;
    }

    private BookingEntity bookingStartingIn(OfferKind kind, CancellationWindow window, long seconds,
            int partySize, boolean paid) {
        BigDecimal price = paid ? new BigDecimal("7500") : BigDecimal.ZERO;
        BookableOfferEntity offer = offer(kind, price, kind == OfferKind.TABLE && paid ? 20 : null);
        // La place est prise pendant que le creneau est encore futur, comme dans la
        // vraie vie : c'est ensuite qu'il devient passe.
        ActivitySlotEntity slot = slotStartingIn(offer, 86_400);
        slot.reserve(partySize);
        if (seconds != 86_400) {
            moveStartTo(slot, Instant.now().plusSeconds(seconds));
        }
        BigDecimal amount = paid ? offer.amountFor(partySize) : BigDecimal.ZERO.setScale(2);
        return BookingEntity.pendingForOffer("YY-TEST", CUSTOMER, slot, partySize, amount, offer.getId(),
                kind, offer.getUnitPrice(), offer.getDepositRate(), window,
                kind == OfferKind.TABLE ? 30 : null, paid ? "mtn" : null, paid ? "+237690123456" : null,
                paid ? "CM" : null);
    }
}
