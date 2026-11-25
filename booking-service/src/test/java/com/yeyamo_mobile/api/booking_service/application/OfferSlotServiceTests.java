package com.yeyamo_mobile.api.booking_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.booking_service.application.OfferDtos.CreateOfferSlot;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.CreateRecurrence;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.RecurrenceResult;
import com.yeyamo_mobile.api.booking_service.application.port.BookingOutboxPort;
import com.yeyamo_mobile.api.booking_service.domain.BookingException;
import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.domain.SlotStatus;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingRepository;

/**
 * Les créneaux d'une offre : uniques, répétés sur douze semaines au plus, fermés,
 * rouverts, et jamais supprimés quand quelqu'un a réservé.
 */
class OfferSlotServiceTests {

    private static final UUID PARTNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final String OWNER = "owner-1";

    private final ActivitySlotRepository slots = mock(ActivitySlotRepository.class);
    private final BookingRepository bookings = mock(BookingRepository.class);
    private final OfferService offerService = mock(OfferService.class);
    private final BookingOutboxPort outbox = mock(BookingOutboxPort.class);

    private OfferSlotService service;
    private BookableOfferEntity offer;

    @BeforeEach
    void setUp() {
        service = new OfferSlotService(slots, bookings, offerService, outbox);
        offer = BookableOfferEntity.draft(PARTNER, OWNER, OfferKind.ACTIVITY, "Visite du marche", null,
                new BigDecimal("2500"), null, null, null, null, "XAF", "CM");
        when(offerService.requireOwned(any(), eq(OWNER))).thenReturn(offer);
        when(slots.save(any(ActivitySlotEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(slots.findExistingStarts(any(), anyList())).thenReturn(List.of());
    }

    // --------------------------------------------------------- créneau unique

    @Test
    @DisplayName("Un créneau unique est créé, rattaché à son offre")
    void singleSlotIsCreated() {
        Instant start = Instant.now().plusSeconds(86_400);
        var view = service.createOne(offer.getId(), new CreateOfferSlot(start, start.plusSeconds(7200), 12),
                OWNER, "c1");

        assertEquals(offer.getId(), view.offerId());
        assertEquals(12, view.capacity());
        assertEquals(12, view.available());
        assertTrue(view.open());
        verify(outbox).append(eq("booking.events"), eq("booking.slot.created"), anyString(), eq("c1"), anyMap());
    }

    @Test
    @DisplayName("Un créneau dans le passé est refusé")
    void pastSlotIsRefused() {
        Instant past = Instant.now().minusSeconds(3600);
        assertEquals("INVALID_SLOT", assertThrows(BookingException.class,
                () -> service.createOne(offer.getId(), new CreateOfferSlot(past, past.plusSeconds(3600), 5),
                        OWNER, "c1")).code());
    }

    // ------------------------------------------------------------ répétition

    @Test
    @DisplayName("Quatre samedis à 10 h donnent exactement quatre créneaux, à 10 h de Douala")
    void weeklyRecurrenceCreatesOneSlotPerWeek() {
        LocalDate from = nextMonday();
        CreateRecurrence command = new CreateRecurrence(List.of("SAT"), List.of("10:00"), 120,
                from, from.plusDays(27), 12);

        RecurrenceResult result = service.createRecurrence(offer.getId(), command, OWNER, "c1");

        assertEquals(4, result.created());
        assertEquals(0, result.skipped());
        // L'heure est celle de Douala : 10 h sur place, quel que soit le fuseau du
        // telephone qui envoie la demande.
        for (var slot : result.slots()) {
            ZonedDateTime douala = slot.startsAt().atZone(ZoneId.of("Africa/Douala"));
            assertEquals(10, douala.getHour());
            assertEquals(java.time.DayOfWeek.SATURDAY, douala.getDayOfWeek());
        }
    }

    @Test
    @DisplayName("Un service de 19 h à 21 h toutes les 30 minutes, du mardi au samedi sur 2 semaines")
    void tableServiceRecurrence() {
        LocalDate from = nextMonday();
        CreateRecurrence command = new CreateRecurrence(
                List.of("TUE", "WED", "THU", "FRI", "SAT"),
                List.of("19:00", "19:30", "20:00", "20:30", "21:00"), 90,
                from, from.plusDays(13), 8);

        RecurrenceResult result = service.createRecurrence(offer.getId(), command, OWNER, "c1");

        // 5 jours x 5 heures x 2 semaines = 50 creneaux.
        assertEquals(50, result.created());
    }

    @Test
    @DisplayName("Treize semaines sont refusées, douze passent")
    void twelveWeeksIsTheLimit() {
        LocalDate from = nextMonday();
        CreateRecurrence tooLong = new CreateRecurrence(List.of("SAT"), List.of("10:00"), 120,
                from, from.plusDays(85), 10);

        BookingException refused = assertThrows(BookingException.class,
                () -> service.createRecurrence(offer.getId(), tooLong, OWNER, "c1"));
        assertEquals("SLOT_RECURRENCE_TOO_LONG", refused.code());
        assertEquals(422, refused.status());

        CreateRecurrence exactly = new CreateRecurrence(List.of("SAT"), List.of("10:00"), 120,
                from, from.plusDays(84), 10);
        assertEquals(12, service.createRecurrence(offer.getId(), exactly, OWNER, "c1").created());
    }

    @Test
    @DisplayName("Au-delà de 200 créneaux, la répétition est refusée sans rien créer")
    void tooManySlotsIsRefused() {
        LocalDate from = nextMonday();
        // 7 jours x 30 heures x 12 semaines = 2 520 creneaux demandes.
        List<String> everyHalfHour = new java.util.ArrayList<>();
        for (int hour = 8; hour < 23; hour++) {
            everyHalfHour.add(String.format("%02d:00", hour));
            everyHalfHour.add(String.format("%02d:30", hour));
        }
        CreateRecurrence command = new CreateRecurrence(
                List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"), everyHalfHour, 60,
                from, from.plusDays(84), 10);

        BookingException refused = assertThrows(BookingException.class,
                () -> service.createRecurrence(offer.getId(), command, OWNER, "c1"));
        assertEquals("SLOT_RECURRENCE_TOO_MANY", refused.code());
        verify(slots, never()).save(any());
    }

    @Test
    @DisplayName("Un créneau déjà existant au même instant est ignoré, pas refusé")
    void existingStartIsSkipped() {
        LocalDate from = nextMonday();
        CreateRecurrence command = new CreateRecurrence(List.of("SAT"), List.of("10:00"), 120,
                from, from.plusDays(27), 12);
        // Le premier samedi existe deja.
        Instant firstSaturday = from.with(java.time.temporal.TemporalAdjusters.nextOrSame(
                java.time.DayOfWeek.SATURDAY)).atTime(10, 0).atZone(OfferSlotService.DOUALA).toInstant();
        when(slots.findExistingStarts(any(), anyList())).thenReturn(List.of(firstSaturday));

        RecurrenceResult result = service.createRecurrence(offer.getId(), command, OWNER, "c1");

        assertEquals(3, result.created());
        assertEquals(1, result.skipped());
    }

    @Test
    @DisplayName("Une période qui finit avant son début est refusée")
    void invertedPeriodIsRefused() {
        LocalDate from = nextMonday();
        CreateRecurrence command = new CreateRecurrence(List.of("SAT"), List.of("10:00"), 120,
                from, from.minusDays(7), 10);
        assertEquals("SLOT_RECURRENCE_INVALID", assertThrows(BookingException.class,
                () -> service.createRecurrence(offer.getId(), command, OWNER, "c1")).code());
    }

    @Test
    @DisplayName("Les créneaux déjà passés de la période sont ignorés")
    void pastOccurrencesAreSkipped() {
        LocalDate lastWeek = LocalDate.now(OfferSlotService.DOUALA).minusDays(7);
        CreateRecurrence command = new CreateRecurrence(
                List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"), List.of("10:00"), 60,
                lastWeek, lastWeek.plusDays(13), 10);

        RecurrenceResult result = service.createRecurrence(offer.getId(), command, OWNER, "c1");

        // Quatorze jours demandes, dont une semaine passee : seuls les jours a venir
        // sont crees, et les autres comptent comme ignores.
        assertTrue(result.created() > 0 && result.created() <= 8);
        assertTrue(result.skipped() >= 6);
    }

    // ------------------------------------------------- fermeture, réouverture

    @Test
    @DisplayName("Un créneau se ferme puis se rouvre")
    void closeThenReopen() {
        ActivitySlotEntity slot = slot();
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));

        assertEquals(SlotStatus.CLOSED, service.close(offer.getId(), slot.getId(), OWNER, "c1").status());
        assertEquals(SlotStatus.OPEN, service.reopen(offer.getId(), slot.getId(), OWNER, "c1").status());
        verify(outbox).append(eq("booking.events"), eq("booking.slot.reopened"), anyString(), eq("c1"), anyMap());
    }

    @Test
    @DisplayName("Un créneau d'une autre offre n'est pas touché")
    void slotOfAnotherOfferIsForbidden() {
        ActivitySlotEntity slot = slot();
        slot.attachOffer(UUID.randomUUID());
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));

        assertEquals("SLOT_FORBIDDEN", assertThrows(BookingException.class,
                () -> service.close(offer.getId(), slot.getId(), OWNER, "c1")).code());
    }

    // ------------------------------------------------- capacité et suppression

    @Test
    @DisplayName("La capacité ne descend pas sous les places réservées")
    void capacityCannotFallBelowReserved() {
        ActivitySlotEntity slot = slot();
        slot.reserve(8);
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));

        assertEquals("SLOT_CAPACITY_BELOW_RESERVED", assertThrows(BookingException.class,
                () -> service.changeCapacity(offer.getId(), slot.getId(), 5, OWNER)).code());
        // La hausse, elle, passe.
        assertEquals(20, service.changeCapacity(offer.getId(), slot.getId(), 20, OWNER).capacity());
    }

    @Test
    @DisplayName("Un créneau réservé ne se supprime pas : c'est l'affaire d'un administrateur")
    void reservedSlotCannotBeDeletedByThePartner() {
        ActivitySlotEntity slot = slot();
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));
        when(bookings.countActiveBySlot(slot.getId())).thenReturn(2L);

        BookingException refused = assertThrows(BookingException.class,
                () -> service.delete(offer.getId(), slot.getId(), OWNER, "c1"));
        assertEquals("SLOT_CANCEL_ADMIN_ONLY", refused.code());
        assertEquals(403, refused.status());
        verify(slots, never()).delete(any());
    }

    @Test
    @DisplayName("Un créneau sans réservation se supprime")
    void emptySlotIsDeleted() {
        ActivitySlotEntity slot = slot();
        when(slots.findLocked(slot.getId())).thenReturn(Optional.of(slot));
        when(bookings.countActiveBySlot(slot.getId())).thenReturn(0L);

        service.delete(offer.getId(), slot.getId(), OWNER, "c1");

        verify(slots).delete(slot);
        verify(outbox).append(eq("booking.events"), eq("booking.slot.deleted"), anyString(), eq("c1"), anyMap());
    }

    // --------------------------------------------------------------- outils

    /** Le lundi suivant, pour que la période ne dépende pas du jour où le test tourne. */
    private static LocalDate nextMonday() {
        return LocalDate.now(OfferSlotService.DOUALA)
                .with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY));
    }

    private ActivitySlotEntity slot() {
        ActivitySlotEntity slot = ActivitySlotEntity.create(offer.getId().toString(),
                com.yeyamo_mobile.api.booking_service.domain.ActivityType.ACTIVITY, OWNER,
                Instant.now().plusSeconds(86_400), Instant.now().plusSeconds(93_600), 12, true,
                new BigDecimal("2500.00"), "XAF", "CM", null);
        slot.attachOffer(offer.getId());
        return slot;
    }

    /** Repère les deux plafonds de la répétition. */
    @Test
    void recurrenceBoundsAreStable() {
        assertEquals(84, OfferSlotService.RECURRENCE_MAX_DAYS);
        assertEquals(200, OfferSlotService.RECURRENCE_MAX_SLOTS);
        assertEquals("Africa/Douala", OfferSlotService.DOUALA.getId());
    }

    @Test
    @DisplayName("La liste par période passe par l'offre du partenaire")
    void listingIsScopedToTheOwner() {
        Instant from = Instant.now();
        when(slots.findByOfferAndPeriod(eq(offer.getId()), any(), any())).thenReturn(List.of(slot()));

        var views = service.list(offer.getId(), OWNER, from, from.plusSeconds(604_800));

        assertEquals(1, views.size());
        verify(offerService).requireOwned(offer.getId(), OWNER);
    }

    @Test
    @DisplayName("Un captureur confirme que la capacité part bien au serveur")
    void capacityReachesThePersistedSlot() {
        Instant start = Instant.now().plusSeconds(86_400);
        service.createOne(offer.getId(), new CreateOfferSlot(start, start.plusSeconds(3600), 7), OWNER, "c1");

        ArgumentCaptor<ActivitySlotEntity> saved = ArgumentCaptor.forClass(ActivitySlotEntity.class);
        verify(slots).save(saved.capture());
        assertEquals(7, saved.getValue().getCapacity());
        assertEquals(offer.getId(), saved.getValue().getOfferId());
        // Le prix du creneau est celui de l'offre : il garde l'ancien modele coherent.
        assertEquals(new BigDecimal("2500.00"), saved.getValue().getUnitPrice());
    }
}
