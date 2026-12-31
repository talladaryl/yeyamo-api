package com.yeyamo_mobile.api.booking_service.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.booking_service.application.port.BookingOutboxPort;
import com.yeyamo_mobile.api.booking_service.domain.BookingException;
import com.yeyamo_mobile.api.booking_service.domain.BookingStatus;
import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.domain.PaymentStatus;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingCheckInEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingHistoryEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingHistoryRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.client.ParticipantIdentityResolver;
import com.yeyamo_mobile.api.booking_service.infrastructure.security.BookingQrTokenService;

/**
 * Ce que P5 ajoute autour d'une réservation : l'annulation selon le délai, le contrôle
 * à l'entrée, et la présence.
 *
 * <p>La création reste celle de {@link BookingApplicationService} — reçu d'idempotence,
 * verrou du créneau, saga de paiement, grâce de 15 minutes — à une chose près : quand
 * le créneau appartient à une offre réservable, le montant et les conditions viennent
 * de l'offre. Ce service fournit ce calcul et les trois nouvelles décisions.</p>
 */
@Service
public class OfferBookingService {

    /** « Présent » devient possible deux heures avant le début. */
    private static final long PRESENT_WINDOW_HOURS = 2;

    private final BookingRepository bookings;
    private final ActivitySlotRepository slots;
    private final BookableOfferRepository offers;
    private final BookingHistoryRepository history;
    private final BookingOutboxPort outbox;
    private final BookingQrTokenService tokens;
    private final ParticipantIdentityResolver identities;
    /** R2 lot B : ce que l'acheteur doit vraiment avancer. */
    private final PaymentsPolicy payments;

    /**
     * Le journal des entrees (F3.2).
     *
     * <p>Injecte par MUTATEUR et {@code required = false}, comme les autres
     * dependances ajoutees apres coup dans ce depot : les constructeurs existants
     * ne bougent pas, donc aucun test n'a besoin d'etre modifie pour compiler.</p>
     *
     * <p><strong>Absent, l'idempotence n'est plus protegee</strong> -- c'est l'etat
     * d'un test qui construit ce service a la main et ne s'interesse pas au double
     * scan. En production, Spring l'injecte toujours : le bean existe des que le
     * depot est sur le chemin de classes.</p>
     */
    private com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingCheckInRepository checkIns;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setCheckIns(
            com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingCheckInRepository value) {
        this.checkIns = value;
    }

    /**
     * Forme a sept arguments, sans {@link PaymentsPolicy}.
     *
     * <p>R2 lot B : conservee pour que les tests existants compilent sans modification.
     * Choisit <strong>explicitement</strong> {@code new PaymentsPolicy(true)}, pour leur
     * conserver le sens qu'ils avaient avant R2 — ils decrivent le parcours payant.</p>
     *
     * <p>Sans effet sur la production : Spring n'appelle que le constructeur annote, ou un
     * {@code null} vaut « paiements fermes ».</p>
     */
    public OfferBookingService(BookingRepository bookings, ActivitySlotRepository slots,
            BookableOfferRepository offers, BookingHistoryRepository history, BookingOutboxPort outbox,
            BookingQrTokenService tokens, ParticipantIdentityResolver identities) {
        this(bookings, slots, offers, history, outbox, tokens, identities, new PaymentsPolicy(true));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public OfferBookingService(BookingRepository bookings, ActivitySlotRepository slots,
            BookableOfferRepository offers, BookingHistoryRepository history, BookingOutboxPort outbox,
            BookingQrTokenService tokens,
            @org.springframework.beans.factory.annotation.Autowired(required = false)
            ParticipantIdentityResolver identities,
            // R2 lot B. Optionnel comme `identities` : les tests existants construisent ce
            // service a la main. Un null vaut « paiements fermes », le sens sur de l'erreur.
            @org.springframework.beans.factory.annotation.Autowired(required = false)
            PaymentsPolicy payments) {
        this.identities = identities;
        this.payments = payments != null ? payments : new PaymentsPolicy(false);
        this.bookings = Objects.requireNonNull(bookings);
        this.slots = Objects.requireNonNull(slots);
        this.offers = Objects.requireNonNull(offers);
        this.history = Objects.requireNonNull(history);
        this.outbox = Objects.requireNonNull(outbox);
        this.tokens = Objects.requireNonNull(tokens);
    }

    // ------------------------------------------------------------ montant dû

    /**
     * Le montant dû pour un groupe sur ce créneau.
     *
     * <p>Jamais lu dans la requête : prix total pour une activité, acompte pour une
     * table, arrondi à l'entier supérieur et porté à 100 FCFA s'il est positif.</p>
     */
    @Transactional(readOnly = true)
    public BigDecimal amountDue(ActivitySlotEntity slot, int partySize) {
        // R2 lot B : zero tant que les paiements sont fermes, pour les deux sources --
        // l'offre, et le prix unitaire du creneau quand il n'a pas d'offre.
        return payments.amountDue(offerOf(slot).map(offer -> offer.amountFor(partySize))
                .orElseGet(() -> slot.getUnitPrice().multiply(BigDecimal.valueOf(partySize))));
    }

    /** L'offre d'un créneau, s'il en a une. Les créneaux d'avant P5 n'en ont pas. */
    @Transactional(readOnly = true)
    public Optional<BookableOfferEntity> offerOf(ActivitySlotEntity slot) {
        return slot.getOfferId() == null ? Optional.empty() : offers.findById(slot.getOfferId());
    }

    // ---------------------------------------------------------------- QR

    /** Le contenu à encoder dans le QR, pour le propriétaire de la réservation. */
    @Transactional(readOnly = true)
    public String qrToken(UUID bookingId, String actor) {
        BookingEntity booking = bookings.findDetailedById(bookingId)
                .orElseThrow(() -> new NoSuchElementException("Reservation introuvable"));
        if (!booking.getUserId().equals(actor)) {
            throw new BookingException("BOOKING_FORBIDDEN", "Cette reservation appartient a quelqu'un d'autre");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED && booking.getStatus() != BookingStatus.CHECKED_IN) {
            throw new BookingException("BOOKING_NOT_CONFIRMED",
                    "Le QR n'existe que pour une reservation confirmee");
        }
        return tokens.issue(booking.getId(), booking.getSlot().getId());
    }

    /**
     * Contrôle à l'entrée, par le partenaire propriétaire de l'offre.
     *
     * <p>Même forme de réponse que le scan des billets : un résultat nommé, jamais une
     * exception, pour que le scanner affiche et continue. {@code complete} n'est pas
     * touché : il sert la fin d'activité, et refuse avant la fin — l'inverse d'un
     * contrôle à l'entrée.</p>
     */
    @Transactional
    public CheckInResult checkIn(String token, UUID slotId, String actor, String correlation) {
        /*
         * F3.2. La forme sans cle derive la sienne du JETON.
         *
         * <p>Elle ne sert plus de route : l'entree par scan passe par la forme a six
         * arguments, dont la cle est obligatoire. Celle-ci reste pour les appelants
         * internes et les tests, et doit donc fournir une cle -- sans quoi elle
         * tomberait sur le refus ci-dessous.</p>
         *
         * <p>Le jeton est un choix sur : il identifie la reservation, il est stable,
         * et il n'est pas devinable. Deux appels successifs avec le meme jeton sont
         * donc vus comme UN SEUL geste -- ce qui est exactement le comportement
         * attendu de cette forme, qui fait entrer tout l'effectif d'un coup.</p>
         */
        return checkIn(token, slotId, null, "token:" + String.valueOf(token).hashCode(), actor, correlation);
    }

    /**
     * Le meme controle, pour un nombre de personnes donne (F3.2).
     *
     * @param people combien de personnes font entrer ; {@code null} ou zero fait
     *     entrer tout le reste, comme avant
     * @param idempotencyKey la cle de la validation, fournie par l'ecran de
     *     l'equipe ; {@code null} accepte, mais le double scan n'est alors plus
     *     protege
     */
    @Transactional
    public CheckInResult checkIn(String token, UUID slotId, Integer people, String idempotencyKey,
            String actor, String correlation) {
        /*
         * F3.2. La cle de tentative est OBLIGATOIRE sur un scan.
         *
         * <p>La route l'exige deja -- {@code @RequestHeader("Idempotency-Key")} sans
         * {@code required = false} --, mais le refus est redit ICI : un appelant
         * interne, ou une route ajoutee plus tard, ne doit pas pouvoir contourner la
         * protection du double scan en omettant simplement l'en-tete.</p>
         *
         * <p>Le refus est un resultat NOMME, pas une exception : le scanner affiche
         * et continue, comme pour tous les autres refus de ce chemin.</p>
         */
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return CheckInResult.of("IDEMPOTENCY_KEY_REQUIRED", null);
        }
        Optional<BookingQrTokenService.Parsed> parsed = tokens.read(token);
        if (parsed.isEmpty()) {
            return CheckInResult.of("INVALID", null);
        }
        ActivitySlotEntity slot = slots.findById(parsed.get().slotId()).orElse(null);
        if (slot == null) {
            return CheckInResult.of("INVALID", null);
        }
        // Le partenaire proprietaire de l'offre, et lui seul. P5 ne couvre pas l'equipe.
        if (!slot.getOwnerUserId().equals(actor)) {
            return CheckInResult.of("ACCESS_DENIED", null);
        }
        if (slotId != null && !slotId.equals(slot.getId())) {
            return CheckInResult.of("WRONG_SLOT", null);
        }
        BookingEntity booking = bookings.findLocked(parsed.get().bookingId()).orElse(null);
        if (booking == null) {
            return CheckInResult.of("INVALID", null);
        }
        if (booking.getStatus() == BookingStatus.CHECKED_IN) {
            return CheckInResult.of("ALREADY_CHECKED_IN", booking);
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            return CheckInResult.of("NOT_CONFIRMED", booking);
        }

        /*
         * F3.2. L'ENTREE PARTIELLE.
         *
         * <p>Sans nombre demande, tout l'effectif entre : c'est le comportement
         * d'avant, et c'est ce que fait la presence marquee a la main. Avec un
         * nombre, seules ces personnes entrent et la reservation garde le reste --
         * elle demeure CONFIRMED tant qu'il reste du monde, pour que le scan
         * suivant la retrouve.</p>
         *
         * <p>Le double scan est idempotent par la CLE DE TENTATIVE : rejouer la
         * meme validation rend le meme resultat sans rien compter de plus. Sans
         * cle -- un appelant d'avant F3.2 --, l'entree est enregistree telle
         * quelle : on ne refuse pas une entree parce que l'ecran est ancien.</p>
         */
        if (checkIns != null && idempotencyKey != null && !idempotencyKey.isBlank()) {
            var replayed = checkIns.findByBookingAndKey(booking.getId(), idempotencyKey.trim());
            if (replayed.isPresent()) {
                // Le rejeu rend le MEME nombre d'entrants que la premiere fois :
                // l'ecran affiche la meme phrase, et rien n'est compte deux fois.
                return CheckInResult.of("CHECKED_IN", booking, replayed.get().getPeople());
            }
        }

        int entering = booking.checkIn(people == null || people <= 0 ? booking.remainingToCheckIn() : people, actor);
        if (entering <= 0) {
            return CheckInResult.of("ALREADY_CHECKED_IN", booking);
        }
        bookings.save(booking);
        if (checkIns != null && idempotencyKey != null && !idempotencyKey.isBlank()) {
            checkIns.save(new BookingCheckInEntity(booking, entering, actor, idempotencyKey.trim()));
        }
        // Le journal porte le COMBIEN : « 2 personnes entrees, 1 restante ».
        history.save(new BookingHistoryEntity(booking.getId(), actor, "CHECKED_IN",
                entering + " personne(s) entree(s), " + booking.remainingToCheckIn() + " restante(s)"));
        outbox.append(BookingApplicationService.BOOKING_EVENTS, "booking.checked_in",
                booking.getId().toString(), correlation, attendancePayload(booking));
        return CheckInResult.of("CHECKED_IN", booking, entering);
    }

    // -------------------------------------------------------------- annulation

    /**
     * Annulation par l'explorateur, selon la copie des conditions.
     *
     * <table>
     *   <tr><td>montant nul, avant le début</td><td>annulée, place rendue</td></tr>
     *   <tr><td>payée, dans le délai</td><td>annulée, remboursement intégral dû</td></tr>
     *   <tr><td>activité payée, hors délai</td><td>refus 409</td></tr>
     *   <tr><td>table payée, hors délai, avant la fin de la tolérance</td>
     *       <td>annulée tardivement, acompte gardé</td></tr>
     *   <tr><td>après le début (activité) ou la tolérance (table)</td><td>refus 409</td></tr>
     * </table>
     */
    @Transactional
    public CancellationOutcome cancel(UUID bookingId, String actor, String reason, String correlation) {
        BookingEntity booking = bookings.findLocked(bookingId)
                .orElseThrow(() -> new NoSuchElementException("Reservation introuvable"));
        if (!booking.getUserId().equals(actor)) {
            throw new BookingException("BOOKING_FORBIDDEN", "Cette reservation appartient a quelqu'un d'autre");
        }
        if (booking.getStatus() != BookingStatus.PENDING && booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new BookingException("BOOKING_CANCELLATION_CLOSED",
                    "Cette reservation ne peut plus etre annulee", 409);
        }
        Instant now = Instant.now();
        Instant start = booking.getSlotStartsAt() == null
                ? booking.getSlot().getStartsAt() : booking.getSlotStartsAt();

        boolean free = !booking.paid();
        boolean inTime = booking.cancellationDeadline() == null || !now.isAfter(booking.cancellationDeadline());
        boolean beforeStart = now.isBefore(start);
        boolean table = booking.getOfferKind() == OfferKind.TABLE;
        Instant tolerance = booking.noShowThreshold();

        if (free) {
            // Une reservation gratuite s'annule jusqu'au debut du creneau, quel que
            // soit le delai choisi par le partenaire : rien n'a ete paye.
            if (!beforeStart) {
                throw closed();
            }
            return apply(booking, Decision.IN_TIME, reason, correlation, now, start);
        }
        if (inTime) {
            return apply(booking, Decision.IN_TIME, reason, correlation, now, start);
        }
        if (!table) {
            // Une activite payee hors delai ne s'annule pas.
            throw closed();
        }
        if (tolerance != null && now.isAfter(tolerance)) {
            throw closed();
        }
        return apply(booking, Decision.LATE, reason, correlation, now, start);
    }

    private CancellationOutcome apply(BookingEntity booking, Decision decision, String reason,
            String correlation, Instant now, Instant start) {
        boolean paid = booking.paid();
        if (decision == Decision.IN_TIME) {
            booking.cancelInTime(reason);
        } else {
            booking.cancelLate(reason);
        }
        bookings.save(booking);

        // La place est rendue tant que le creneau n'a pas commence.
        if (now.isBefore(start)) {
            ActivitySlotEntity slot = slots.findLocked(booking.getSlot().getId()).orElseThrow();
            slot.release(booking.getQuantity());
            slots.save(slot);
        }
        String action = decision == Decision.IN_TIME ? "CANCELLED" : "CANCELLED_LATE";
        history.save(new BookingHistoryEntity(booking.getId(), booking.getUserId(), action, reason));

        boolean refundDue = decision == Decision.IN_TIME && paid;
        if (refundDue) {
            // Aucun appel au fournisseur de paiement : le remboursement est manuel en
            // V1. L'etat REFUND_REQUESTED le dit et se filtre dans la console, et
            // l'evenement alimentera la liste unique de P7.
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("sourceType", "BOOKING");
            payload.put("sourceId", booking.getId().toString());
            payload.put("amount", booking.getTotalAmount());
            payload.put("currency", booking.getCurrency());
            payload.put("reason", "CUSTOMER_CANCELLATION_IN_TIME");
            outbox.append(BookingApplicationService.BOOKING_EVENTS, "booking.refund_required",
                    booking.getId().toString(), correlation, payload);
        }
        outbox.append(BookingApplicationService.BOOKING_EVENTS,
                decision == Decision.IN_TIME ? "booking.cancelled" : "booking.cancelled_late",
                booking.getId().toString(), correlation, cancellationPayload(booking, refundDue));
        return new CancellationOutcome(booking.getId(), booking.getStatus(), booking.getPaymentStatus(),
                refundDue, booking.getAmountRetained(), refundDue ? booking.getTotalAmount() : BigDecimal.ZERO);
    }

    // ----------------------------------------------------- retard et présence

    /**
     * Les réservations d'un créneau, pour la liste des participants du partenaire.
     *
     * <p>{@code authorization} est l'en-tête de l'appelant, transmis à user-service pour
     * résoudre les noms affichés. Sans lui — ou si user-service se tait — chaque ligne
     * retombe sur « Client » et les quatre derniers caractères de sa référence, jamais
     * sur l'identifiant du compte.</p>
     */
    @Transactional(readOnly = true)
    public List<ParticipantView> participants(UUID slotId, String actor, String authorization) {
        ActivitySlotEntity slot = slots.findById(slotId)
                .orElseThrow(() -> new NoSuchElementException("Creneau introuvable"));
        if (!slot.getOwnerUserId().equals(actor)) {
            throw new BookingException("BOOKING_FORBIDDEN", "Ce creneau appartient a un autre partenaire");
        }
        Instant tolerance = null;
        Optional<BookableOfferEntity> offer = offerOf(slot);
        if (offer.isPresent() && offer.get().getLateToleranceMinutes() != null) {
            tolerance = slot.getStartsAt().plusSeconds(offer.get().getLateToleranceMinutes() * 60L);
        }
        Instant noShowFrom = tolerance == null ? slot.getStartsAt() : tolerance;
        boolean noShowAllowed = Instant.now().isAfter(noShowFrom);
        List<BookingEntity> active = bookings.findBySlot(slotId).stream()
                .filter(booking -> booking.getStatus() != BookingStatus.CANCELLED
                        && booking.getStatus() != BookingStatus.CANCELLED_LATE)
                .toList();
        // Les noms sont resolus en un seul passage, identifiants dedupliques.
        Map<String, String> names = identities == null ? Map.of()
                : identities.displayNames(active.stream().map(BookingEntity::getUserId).toList(), authorization);
        return active.stream()
                .map(booking -> new ParticipantView(booking.getId(),
                        names.getOrDefault(booking.getUserId(),
                                ParticipantIdentityResolver.fallbackName(booking.getReference())),
                        booking.getReference(), booking.getQuantity(), booking.getStatus(),
                        booking.getCheckedInAt(),
                        booking.paid() ? booking.getTotalAmount() : BigDecimal.ZERO,
                        booking.getAmountRetained(), noShowAllowed))
                .toList();
    }

    /**
     * Marque une présence ou une absence.
     *
     * <p>« Présent » devient possible deux heures avant le début — assez tôt pour une
     * arrivée anticipée, assez tard pour qu'un clic la veille ne compte pas.
     * « Absent » n'est possible qu'<strong>après</strong> la tolérance de retard : avant,
     * la personne n'est pas en retard, elle est attendue.</p>
     */
    @Transactional
    public ParticipantView markAttendance(UUID bookingId, String status, String actor, String correlation) {
        BookingEntity booking = bookings.findLocked(bookingId)
                .orElseThrow(() -> new NoSuchElementException("Reservation introuvable"));
        ActivitySlotEntity slot = booking.getSlot();
        if (!slot.getOwnerUserId().equals(actor)) {
            throw new BookingException("BOOKING_FORBIDDEN", "Cette reservation appartient a un autre partenaire");
        }
        Instant now = Instant.now();
        Instant start = booking.getSlotStartsAt() == null ? slot.getStartsAt() : booking.getSlotStartsAt();
        if ("PRESENT".equals(status)) {
            if (now.isBefore(start.minusSeconds(PRESENT_WINDOW_HOURS * 3600))) {
                throw new BookingException("BOOKING_ATTENDANCE_TOO_EARLY",
                        "La presence se marque a partir de deux heures avant le debut", 409);
            }
            booking.checkIn(actor);
        } else if ("NO_SHOW".equals(status)) {
            Instant threshold = booking.noShowThreshold() == null ? start : booking.noShowThreshold();
            if (!now.isAfter(threshold)) {
                throw new BookingException("BOOKING_NO_SHOW_TOO_EARLY",
                        "Le delai de retard n'est pas encore ecoule", 409,
                        Map.of("allowedFrom", threshold.toString()));
            }
            booking.markNoShow(actor);
        } else {
            throw new BookingException("BOOKING_ATTENDANCE_INVALID", "Statut de presence inconnu", 400);
        }
        bookings.save(booking);
        history.save(new BookingHistoryEntity(booking.getId(), actor, status, "Presence marquee a la main"));
        outbox.append(BookingApplicationService.BOOKING_EVENTS,
                "PRESENT".equals(status) ? "booking.checked_in" : "booking.no_show",
                booking.getId().toString(), correlation, attendancePayload(booking));
        return new ParticipantView(booking.getId(),
                ParticipantIdentityResolver.fallbackName(booking.getReference()), booking.getReference(),
                booking.getQuantity(), booking.getStatus(), booking.getCheckedInAt(),
                booking.paid() ? booking.getTotalAmount() : BigDecimal.ZERO, booking.getAmountRetained(), true);
    }

    // --------------------------------------------------------------- outils

    private BookingException closed() {
        return new BookingException("BOOKING_CANCELLATION_CLOSED",
                "Cette reservation ne peut plus etre annulee", 409);
    }

    private Map<String, Object> cancellationPayload(BookingEntity booking, boolean refundDue) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bookingId", booking.getId().toString());
        payload.put("userId", booking.getUserId());
        payload.put("offerId", booking.getOfferId() == null ? null : booking.getOfferId().toString());
        payload.put("slotId", booking.getSlot().getId().toString());
        payload.put("ownerUserId", booking.getSlot().getOwnerUserId());
        /*
         * G4 R76. L'EFFECTIF et le MONTANT, pour que l'annulation puisse
         * defaire exactement ce que la confirmation avait fait.
         *
         * <p>`booking.confirmed` porte `quantity` et `amount` ; cette charge
         * utile-ci ne portait ni l'un ni l'autre. Une reservation de trois
         * personnes a 2 500 FCFA, puis annulee, retirait donc UNE personne et
         * ZERO franc du tableau de bord : deux personnes et la totalite du
         * montant restaient affichees comme dues. L'asymetrie etait plus
         * dangereuse que l'absence, parce qu'elle produisait un chiffre faux
         * plutot qu'un chiffre vide.</p>
         *
         * <p>`amountRetained` reste distinct : c'est ce que le partenaire garde
         * sur une annulation tardive, et c'est lui qui fait la difference entre
         * `booking.cancelled` et `booking.cancelled_late`.</p>
         */
        payload.put("quantity", booking.getQuantity());
        payload.put("amount", booking.getTotalAmount());
        payload.put("status", booking.getStatus().name());
        payload.put("paymentStatus", booking.getPaymentStatus().name());
        payload.put("refundDue", refundDue);
        payload.put("amountRetained", booking.getAmountRetained());
        payload.put("currency", booking.getCurrency());
        return payload;
    }

    private Map<String, Object> attendancePayload(BookingEntity booking) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bookingId", booking.getId().toString());
        payload.put("offerId", booking.getOfferId() == null ? null : booking.getOfferId().toString());
        payload.put("slotId", booking.getSlot().getId().toString());
        /*
         * G4 R76. Le PROPRIETAIRE du creneau, et le nombre de personnes.
         *
         * <p>Sans eux, analytics-service recevait bien `booking.checked_in`
         * mais ne pouvait le rattacher a personne : toutes les autres charges
         * utiles de booking-service portent `ownerUserId`, celle-ci l'avait
         * oublie, et les entrees scannees restaient donc a zero.</p>
         *
         * <p>Ajout de champs OPTIONNELS : un consommateur qui les ignore se
         * comporte exactement comme avant.</p>
         */
        payload.put("ownerUserId", booking.getSlot().getOwnerUserId());
        payload.put("quantity", booking.getQuantity());
        payload.put("status", booking.getStatus().name());
        payload.put("checkedInAt", booking.getCheckedInAt() == null ? null : booking.getCheckedInAt().toString());
        payload.put("amountRetained", booking.getAmountRetained());
        return payload;
    }

    private enum Decision { IN_TIME, LATE }

    /** Le résultat d'un contrôle, de la même forme que le scan d'un billet. */
    public record CheckInResult(String result, UUID bookingId, String reference, Integer partySize,
            BookingStatus status, Instant checkedInAt,
            /**
             * Combien de personnes sont DEJA entrees (F3.2).
             *
             * <p>C'est ce que l'ecran de l'equipe affiche : « 3 personnes ·
             * 1 entree ». Ajout en fin de record, donc aucun appel positionnel
             * existant ne se decale.</p>
             */
            Integer checkedInCount,
            /** Combien peuvent encore entrer. Zero quand tout le monde est entre. */
            Integer remaining,
            /**
             * Combien de personnes viennent d'entrer, PAR CE SCAN (F3.2).
             *
             * <p>Distinct de {@code checkedInCount}, qui est le cumul de la
             * reservation. Sans lui, l'ecran de l'equipe ne pouvait qu'ajouter 1 a
             * son compteur de session : un groupe de trois entrant d'un seul scan
             * y comptait pour une personne. Nul sur un refus, et sur les chemins
             * qui ne font entrer personne.</p>
             */
            Integer entered) {

        static CheckInResult of(String result, BookingEntity booking) {
            return of(result, booking, null);
        }

        static CheckInResult of(String result, BookingEntity booking, Integer entered) {
            if (booking == null) {
                return new CheckInResult(result, null, null, null, null, null, null, null, entered);
            }
            return new CheckInResult(result, booking.getId(), booking.getReference(), booking.getQuantity(),
                    booking.getStatus(), booking.getCheckedInAt(),
                    booking.getCheckedInCount(), booking.remainingToCheckIn(), entered);
        }
    }

    /** Ce que l'explorateur apprend de son annulation. */
    public record CancellationOutcome(UUID bookingId, BookingStatus status, PaymentStatus paymentStatus,
            boolean refundDue, BigDecimal amountRetained, BigDecimal refundAmount) {}

    /**
     * Une ligne de la liste des participants d'un créneau.
     *
     * <p>{@code displayName} remplace l'identifiant de compte qui s'y trouvait : un
     * partenaire n'a pas besoin de l'identifiant de ses clients, et le lui montrer
     * serait une donnée personnelle de plus sans usage. {@code noShowAllowed} est
     * calculé par le serveur : l'écran n'a pas à redériver la tolérance de retard.</p>
     */
    public record ParticipantView(UUID bookingId, String displayName, String reference, int partySize,
            BookingStatus status, Instant checkedInAt, BigDecimal amountPaid, BigDecimal amountRetained,
            boolean noShowAllowed) {}
}
