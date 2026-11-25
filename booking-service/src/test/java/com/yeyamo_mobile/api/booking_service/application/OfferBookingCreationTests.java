package com.yeyamo_mobile.api.booking_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.booking_service.application.BookingDtos.CreateBooking;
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
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.CommandReceiptRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.PaymentSagaRepository;

/**
 * Réserver une offre : le montant vient du serveur, et les conditions sont recopiées
 * sur la réservation.
 *
 * <p>Le chemin est celui qui existait — reçu d'idempotence, verrou du créneau, saga de
 * paiement, grâce de 15 minutes — et c'est voulu : P5 n'en écrit pas un second.</p>
 */
class OfferBookingCreationTests {

    private static final UUID PARTNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final String OWNER = "owner-1";

    private final ActivitySlotRepository slots = mock(ActivitySlotRepository.class);
    private final BookingRepository bookings = mock(BookingRepository.class);
    private final PaymentSagaRepository sagas = mock(PaymentSagaRepository.class);
    private final CommandReceiptRepository receipts = mock(CommandReceiptRepository.class);
    private final BookingHistoryRepository history = mock(BookingHistoryRepository.class);
    private final BookingOutboxPort outbox = mock(BookingOutboxPort.class);
    private final BookingReferenceGenerator references = mock(BookingReferenceGenerator.class);
    private final BookableOfferRepository offers = mock(BookableOfferRepository.class);

    private BookingApplicationService service;

    @BeforeEach
    void setUp() {
        service = new BookingApplicationService(slots, bookings, sagas, receipts, history, outbox, references,
                null, null, null, null, offers);
        when(bookings.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(slots.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(sagas.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(references.next()).thenReturn("YY-ABCDEFGHJKLM");
    }

    @Test
    @DisplayName("Une activité à 2 500 pour 2 personnes se paie 5 000, et copie ses conditions")
    void activityBookingUsesTheFullPrice() {
        BookableOfferEntity offer = offer(OfferKind.ACTIVITY, new BigDecimal("2500"), null);
        ActivitySlotEntity slot = slotOf(offer);
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));

        var view = service.create("customer-1", new CreateBooking(slot.getId(), 2, "mtn", "+237690123456"),
                "key-1", "c1", "CM");

        assertEquals(new BigDecimal("5000.00"), view.totalAmount());
        assertEquals(BookingStatus.PENDING, view.status());

        ArgumentCaptor<BookingEntity> saved = ArgumentCaptor.forClass(BookingEntity.class);
        verify(bookings).save(saved.capture());
        BookingEntity booking = saved.getValue();
        assertEquals(offer.getId(), booking.getOfferId());
        assertEquals(OfferKind.ACTIVITY, booking.getOfferKind());
        assertEquals(CancellationWindow.HOURS_48, booking.getCancellationWindow());
        assertEquals(slot.getStartsAt(), booking.getSlotStartsAt());
    }

    @Test
    @DisplayName("Une table à 7 500 de prix moyen pour 2 personnes paie l'acompte de 3 000")
    void tableBookingPaysTheDeposit() {
        BookableOfferEntity offer = offer(OfferKind.TABLE, new BigDecimal("7500"), 20);
        ActivitySlotEntity slot = slotOf(offer);
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));

        var view = service.create("customer-1", new CreateBooking(slot.getId(), 2, "mtn", "+237690123456"),
                "key-1", "c1", "CM");

        assertEquals(new BigDecimal("3000.00"), view.totalAmount());
        ArgumentCaptor<BookingEntity> saved = ArgumentCaptor.forClass(BookingEntity.class);
        verify(bookings).save(saved.capture());
        assertEquals(20, saved.getValue().getDepositRate());
        assertEquals(30, saved.getValue().getLateToleranceMinutes());
        assertEquals(CancellationWindow.HOURS_2, saved.getValue().getCancellationWindow());
    }

    @Test
    @DisplayName("Une offre gratuite est confirmée sur place, sans opérateur ni paiement")
    void freeOfferIsConfirmedImmediately() {
        BookableOfferEntity offer = offer(OfferKind.ACTIVITY, BigDecimal.ZERO, null);
        ActivitySlotEntity slot = slotOf(offer);
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));

        var view = service.create("customer-1", new CreateBooking(slot.getId(), 3), "key-1", "c1", "CM");

        assertEquals(BookingStatus.CONFIRMED, view.status());
        assertEquals(PaymentStatus.NOT_REQUIRED, view.paymentStatus());
        assertEquals(0, view.totalAmount().signum());
        verifyNoInteractions(sagas);
        verify(outbox, never()).append(eq("payment.commands"), anyString(), anyString(), anyString(), anyMap());
    }

    @Test
    @DisplayName("Un groupe plus grand que la taille maximale est refusé")
    void partyLargerThanTheMaximumIsRefused() {
        BookableOfferEntity offer = offer(OfferKind.TABLE, new BigDecimal("7500"), 20);
        offer.applyRules(CancellationWindow.HOURS_2, 30, 4);
        ActivitySlotEntity slot = slotOf(offer);
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));

        BookingException refused = assertThrows(BookingException.class,
                () -> service.create("customer-1", new CreateBooking(slot.getId(), 6, "mtn", "+237690123456"),
                        "key-1", "c1", "CM"));
        assertEquals("BOOKING_PARTY_TOO_LARGE", refused.code());
        assertEquals(4, refused.details().get("maxPartySize"));
    }

    @Test
    @DisplayName("Un créneau complet refuse la réservation")
    void fullSlotIsRefused() {
        BookableOfferEntity offer = offer(OfferKind.ACTIVITY, new BigDecimal("2500"), null);
        ActivitySlotEntity slot = slotOf(offer);
        slot.reserve(slot.getCapacity());
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));

        assertEquals("SLOT_UNAVAILABLE", assertThrows(BookingException.class,
                () -> service.create("customer-1", new CreateBooking(slot.getId(), 1, "mtn", "+237690123456"),
                        "key-1", "c1", "CM")).code());
    }

    @Test
    @DisplayName("Un créneau fermé refuse la réservation")
    void closedSlotIsRefused() {
        BookableOfferEntity offer = offer(OfferKind.ACTIVITY, new BigDecimal("2500"), null);
        ActivitySlotEntity slot = slotOf(offer);
        slot.close();
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));

        assertEquals("SLOT_UNAVAILABLE", assertThrows(BookingException.class,
                () -> service.create("customer-1", new CreateBooking(slot.getId(), 1, "mtn", "+237690123456"),
                        "key-1", "c1", "CM")).code());
    }

    @Test
    @DisplayName("Un créneau sans offre garde exactement son comportement d'avant P5")
    void legacySlotIsUnchanged() {
        ActivitySlotEntity legacy = ActivitySlotEntity.create("activite-libre", OWNER,
                Instant.now().plusSeconds(86_400), Instant.now().plusSeconds(93_600), 10,
                new BigDecimal("1000.00"), "XAF", "CM");
        when(slots.findLocked(legacy.getId())).thenReturn(Optional.of(legacy));

        var view = service.create("customer-1", new CreateBooking(legacy.getId(), 2, "mtn", "+237690123456"),
                "key-1", "c1", "CM");

        assertEquals(new BigDecimal("2000.00"), view.totalAmount());
        ArgumentCaptor<BookingEntity> saved = ArgumentCaptor.forClass(BookingEntity.class);
        verify(bookings).save(saved.capture());
        // Aucune condition copiee : il n'y a pas d'offre derriere.
        assertEquals(null, saved.getValue().getOfferId());
        assertEquals(null, saved.getValue().getCancellationWindow());
    }

    @Test
    @DisplayName("La vue rend la copie des conditions et la date limite d'annulation")
    void viewCarriesTheCopiedConditions() {
        BookableOfferEntity offer = offer(OfferKind.TABLE, new BigDecimal("7500"), 20);
        ActivitySlotEntity slot = slotOf(offer);
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));

        var view = service.create("customer-1", new CreateBooking(slot.getId(), 2, "mtn", "+237690123456"),
                "key-1", "c1", "CM");

        // Le mobile lit `offerId` pour choisir la route d'annulation de P5.
        assertEquals(offer.getId(), view.offerId());
        assertEquals(OfferKind.TABLE, view.offerKind());
        assertEquals(20, view.depositRate());
        assertEquals(CancellationWindow.HOURS_2, view.cancellationWindow());
        assertEquals(30, view.lateToleranceMinutes());
        assertEquals(slot.getStartsAt(), view.slotStartsAt());
        // Deux heures avant le debut : la prevision n'est pas recalculee par l'ecran.
        assertEquals(slot.getStartsAt().minusSeconds(7_200), view.cancellationDeadline());
        assertEquals(0, view.amountRetained().signum());
        assertEquals(null, view.checkedInAt());
    }

    @Test
    @DisplayName("La vue d'une reservation sans offre laisse les conditions vides")
    void legacyViewHasNoConditions() {
        ActivitySlotEntity legacy = ActivitySlotEntity.create("activite-libre", OWNER,
                Instant.now().plusSeconds(86_400), Instant.now().plusSeconds(93_600), 10,
                new BigDecimal("1000.00"), "XAF", "CM");
        when(slots.findLocked(legacy.getId())).thenReturn(Optional.of(legacy));

        var view = service.create("customer-1", new CreateBooking(legacy.getId(), 2, "mtn", "+237690123456"),
                "key-1", "c1", "CM");

        assertEquals(null, view.offerId());
        assertEquals(null, view.cancellationWindow());
        assertEquals(null, view.cancellationDeadline());
    }

    private static BookableOfferEntity offer(OfferKind kind, BigDecimal price, Integer depositRate) {
        return BookableOfferEntity.draft(PARTNER, OWNER, kind, "Offre de test", null, price, depositRate,
                null, null, null, "XAF", "CM");
    }

    private static ActivitySlotEntity slotOf(BookableOfferEntity offer) {
        ActivitySlotEntity slot = ActivitySlotEntity.create(offer.getId().toString(), ActivityType.ACTIVITY,
                OWNER, Instant.now().plusSeconds(86_400), Instant.now().plusSeconds(93_600), 10,
                offer.getUnitPrice().signum() > 0, offer.getUnitPrice(), "XAF", "CM", null);
        slot.attachOffer(offer.getId());
        return slot;
    }
}
