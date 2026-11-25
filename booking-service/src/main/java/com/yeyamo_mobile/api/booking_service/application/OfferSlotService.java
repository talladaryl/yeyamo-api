package com.yeyamo_mobile.api.booking_service.application;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.booking_service.application.OfferDtos.CreateOfferSlot;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.CreateRecurrence;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.OfferSlotView;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.RecurrenceResult;
import com.yeyamo_mobile.api.booking_service.application.port.BookingOutboxPort;
import com.yeyamo_mobile.api.booking_service.domain.ActivityType;
import com.yeyamo_mobile.api.booking_service.domain.BookingException;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingRepository;

/**
 * Les créneaux d'une offre : uniques, ou répétés chaque semaine.
 *
 * <p>Un créneau ne porte que son horaire et sa capacité ; le tarif, le lieu et les
 * règles viennent de l'offre. C'est pourquoi le prix posé sur
 * {@code activity_slots} est celui de l'offre au moment de la création : il garde
 * l'ancien modèle cohérent sans devenir une seconde source de vérité — le montant
 * d'une réservation est calculé depuis l'offre (palier 2).</p>
 */
@Service
public class OfferSlotService {

    /** Les heures de la répétition sont lues à l'heure de Douala. */
    public static final ZoneId DOUALA = ZoneId.of("Africa/Douala");
    /** Douze semaines, bornes comprises. */
    public static final int RECURRENCE_MAX_DAYS = 84;
    /** Au plus deux cents créneaux par appel : au-delà, la saisie est à revoir. */
    public static final int RECURRENCE_MAX_SLOTS = 200;

    private final ActivitySlotRepository slots;
    private final BookingRepository bookings;
    private final OfferService offerService;
    private final BookingOutboxPort outbox;

    public OfferSlotService(ActivitySlotRepository slots, BookingRepository bookings, OfferService offerService,
            BookingOutboxPort outbox) {
        this.slots = Objects.requireNonNull(slots);
        this.bookings = Objects.requireNonNull(bookings);
        this.offerService = Objects.requireNonNull(offerService);
        this.outbox = Objects.requireNonNull(outbox);
    }

    @Transactional
    public OfferSlotView createOne(UUID offerId, CreateOfferSlot command, String actor, String correlation) {
        BookableOfferEntity offer = offerService.requireOwned(offerId, actor);
        requireFuture(command.startsAt(), command.endsAt());
        ActivitySlotEntity slot = newSlot(offer, command.startsAt(), command.endsAt(), command.capacity());
        ActivitySlotEntity saved = slots.save(slot);
        outbox.append(BookingApplicationService.BOOKING_EVENTS, "booking.slot.created", saved.getId().toString(),
                correlation, Map.of("slotId", saved.getId().toString(), "offerId", offerId.toString(),
                        "startsAt", saved.getStartsAt().toString(), "capacity", saved.getCapacity()));
        return OfferService.slotView(saved);
    }

    /**
     * Crée une série hebdomadaire.
     *
     * <p>Un créneau qui commencerait exactement à la même seconde qu'un créneau
     * existant de la même offre est <strong>ignoré</strong>, pas refusé : relancer une
     * répétition après l'avoir élargie ne doit pas échouer en bloc. La contrainte
     * {@code uk_activity_slot(activity_id, starts_at)} dit la même chose en base.</p>
     */
    @Transactional
    public RecurrenceResult createRecurrence(UUID offerId, CreateRecurrence command, String actor,
            String correlation) {
        BookableOfferEntity offer = offerService.requireOwned(offerId, actor);
        if (command.untilDate().isBefore(command.fromDate())) {
            throw new BookingException("SLOT_RECURRENCE_INVALID", "La fin de la periode precede son debut", 422);
        }
        long days = ChronoUnit.DAYS.between(command.fromDate(), command.untilDate());
        if (days > RECURRENCE_MAX_DAYS) {
            throw new BookingException("SLOT_RECURRENCE_TOO_LONG",
                    "La repetition ne peut pas depasser 12 semaines", 422,
                    Map.of("maxDays", RECURRENCE_MAX_DAYS));
        }
        Set<DayOfWeek> weekdays = parseWeekdays(command.weekdays());
        List<LocalTime> times = parseTimes(command.startTimes());

        // Les instants voulus, dans l'ordre, sans doublon.
        LinkedHashSet<Instant> wanted = new LinkedHashSet<>();
        for (LocalDate date = command.fromDate(); !date.isAfter(command.untilDate()); date = date.plusDays(1)) {
            if (!weekdays.contains(date.getDayOfWeek())) {
                continue;
            }
            for (LocalTime time : times) {
                wanted.add(date.atTime(time).atZone(DOUALA).toInstant());
            }
        }
        if (wanted.size() > RECURRENCE_MAX_SLOTS) {
            throw new BookingException("SLOT_RECURRENCE_TOO_MANY",
                    "Au maximum 200 creneaux par envoi, " + wanted.size() + " demandes", 422,
                    Map.of("requested", wanted.size(), "maximum", RECURRENCE_MAX_SLOTS));
        }
        Instant now = Instant.now();
        List<Instant> candidates = wanted.stream().filter(start -> start.isAfter(now)).toList();
        Set<Instant> existing = candidates.isEmpty() ? Set.of()
                : Set.copyOf(slots.findExistingStarts(offerId, candidates));

        List<OfferSlotView> created = new ArrayList<>();
        int skipped = wanted.size() - candidates.size();
        for (Instant start : candidates) {
            if (existing.contains(start)) {
                skipped++;
                continue;
            }
            ActivitySlotEntity slot = newSlot(offer, start, start.plusSeconds(command.durationMinutes() * 60L),
                    command.capacity());
            created.add(OfferService.slotView(slots.save(slot)));
        }
        outbox.append(BookingApplicationService.BOOKING_EVENTS, "booking.slots.recurrence_created",
                offerId.toString(), correlation,
                Map.of("offerId", offerId.toString(), "created", created.size(), "skipped", skipped));
        return new RecurrenceResult(created.size(), skipped, created);
    }

    @Transactional(readOnly = true)
    public List<OfferSlotView> list(UUID offerId, String actor, Instant from, Instant until) {
        offerService.requireOwned(offerId, actor);
        Instant start = from == null ? Instant.now().minus(1, ChronoUnit.DAYS) : from;
        Instant end = until == null ? start.plus(30, ChronoUnit.DAYS) : until;
        return slots.findByOfferAndPeriod(offerId, start, end).stream().map(OfferService::slotView).toList();
    }

    @Transactional
    public OfferSlotView close(UUID offerId, UUID slotId, String actor, String correlation) {
        ActivitySlotEntity slot = ownedSlot(offerId, slotId, actor);
        slot.close();
        ActivitySlotEntity saved = slots.save(slot);
        outbox.append(BookingApplicationService.BOOKING_EVENTS, "booking.slot.closed", slotId.toString(),
                correlation, Map.of("slotId", slotId.toString(), "offerId", offerId.toString()));
        return OfferService.slotView(saved);
    }

    @Transactional
    public OfferSlotView reopen(UUID offerId, UUID slotId, String actor, String correlation) {
        ActivitySlotEntity slot = ownedSlot(offerId, slotId, actor);
        slot.reopen();
        ActivitySlotEntity saved = slots.save(slot);
        outbox.append(BookingApplicationService.BOOKING_EVENTS, "booking.slot.reopened", slotId.toString(),
                correlation, Map.of("slotId", slotId.toString(), "offerId", offerId.toString()));
        return OfferService.slotView(saved);
    }

    @Transactional
    public OfferSlotView changeCapacity(UUID offerId, UUID slotId, int capacity, String actor) {
        ActivitySlotEntity slot = ownedSlot(offerId, slotId, actor);
        slot.changeCapacity(capacity);
        return OfferService.slotView(slots.save(slot));
    }

    /**
     * Supprime un créneau sans réservation.
     *
     * <p>Un créneau qui en a ne se supprime pas : seul un administrateur peut annuler
     * une séance déjà vendue, parce qu'il faut alors prévenir et rembourser des
     * personnes. Le refus est un 403 {@code SLOT_CANCEL_ADMIN_ONLY}.</p>
     */
    @Transactional
    public void delete(UUID offerId, UUID slotId, String actor, String correlation) {
        ActivitySlotEntity slot = ownedSlot(offerId, slotId, actor);
        long active = bookings.countActiveBySlot(slotId);
        if (active > 0) {
            throw new BookingException("SLOT_CANCEL_ADMIN_ONLY",
                    "Ce creneau a des reservations : son annulation releve de l'assistance", 403,
                    Map.of("activeBookings", active));
        }
        slots.delete(slot);
        outbox.append(BookingApplicationService.BOOKING_EVENTS, "booking.slot.deleted", slotId.toString(),
                correlation, Map.of("slotId", slotId.toString(), "offerId", offerId.toString()));
    }

    // --------------------------------------------------------------- outils

    private ActivitySlotEntity ownedSlot(UUID offerId, UUID slotId, String actor) {
        offerService.requireOwned(offerId, actor);
        ActivitySlotEntity slot = slots.findLocked(slotId)
                .orElseThrow(() -> new NoSuchElementException("Creneau introuvable"));
        if (!offerId.equals(slot.getOfferId())) {
            throw new BookingException("SLOT_FORBIDDEN", "Ce creneau n'appartient pas a cette offre");
        }
        return slot;
    }

    private ActivitySlotEntity newSlot(BookableOfferEntity offer, Instant start, Instant end, int capacity) {
        BigDecimal price = offer.getUnitPrice();
        ActivitySlotEntity slot = ActivitySlotEntity.create(offer.getId().toString(), ActivityType.ACTIVITY,
                offer.getOwnerUserId(), start, end, capacity, price.signum() > 0, price, offer.getCurrency(),
                offer.getCountryCode(), offer.getPlaceId());
        slot.attachOffer(offer.getId());
        return slot;
    }

    private void requireFuture(Instant start, Instant end) {
        if (start == null || end == null || !start.isAfter(Instant.now()) || !end.isAfter(start)) {
            throw new BookingException("INVALID_SLOT", "Un creneau commence dans le futur et finit apres son debut");
        }
    }

    private Set<DayOfWeek> parseWeekdays(List<String> raw) {
        EnumSet<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (String value : raw) {
            days.add(switch (value) {
                case "MON" -> DayOfWeek.MONDAY;
                case "TUE" -> DayOfWeek.TUESDAY;
                case "WED" -> DayOfWeek.WEDNESDAY;
                case "THU" -> DayOfWeek.THURSDAY;
                case "FRI" -> DayOfWeek.FRIDAY;
                case "SAT" -> DayOfWeek.SATURDAY;
                case "SUN" -> DayOfWeek.SUNDAY;
                default -> throw new BookingException("SLOT_RECURRENCE_INVALID", "Jour inconnu : " + value, 422);
            });
        }
        return days;
    }

    private List<LocalTime> parseTimes(List<String> raw) {
        List<LocalTime> times = new ArrayList<>();
        for (String value : raw) {
            try {
                LocalTime time = LocalTime.parse(value);
                if (!times.contains(time)) {
                    times.add(time);
                }
            } catch (RuntimeException invalid) {
                throw new BookingException("SLOT_RECURRENCE_INVALID", "Heure illisible : " + value, 422);
            }
        }
        times.sort(LocalTime::compareTo);
        return times;
    }
}
