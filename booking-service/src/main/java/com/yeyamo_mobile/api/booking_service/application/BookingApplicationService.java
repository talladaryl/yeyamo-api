package com.yeyamo_mobile.api.booking_service.application;

import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import com.yeyamo_mobile.api.booking_service.partner.PartnerStatusGuard;
import org.springframework.transaction.annotation.Transactional;
import com.yeyamo_mobile.api.booking_service.application.BookingDtos.*;
import com.yeyamo_mobile.api.booking_service.application.port.BookingOutboxPort;
import com.yeyamo_mobile.api.booking_service.domain.*;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.*;
import com.yeyamo_mobile.api.booking_service.infrastructure.client.ExperienceCatalogClient;
import com.yeyamo_mobile.shared.country.CountryConfigClient;
import com.yeyamo_mobile.shared.country.CountryConfigClient.CountryFeature;

@Service
public class BookingApplicationService {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(BookingApplicationService.class);

    public static final String BOOKING_EVENTS = "booking.events", PAYMENT_COMMANDS = "payment.commands";
    private static final Set<String> MOBILE_MONEY_OPERATORS = Set.of("mtn", "orange", "moov", "airtel", "mpesa", "wave", "free", "tmoney", "afrimoney");

    private final ActivitySlotRepository slots;
    private final PartnerStatusGuard partnerStatus;
    private final BookingRepository bookings;
    private final PaymentSagaRepository sagas;
    private final CommandReceiptRepository receipts;
    private final BookingHistoryRepository history;
    private final BookingOutboxPort outbox;
    private final BookingReferenceGenerator references;
    /** R2 lot B : ce que l'acheteur doit vraiment avancer. Jamais null. */
    private final PaymentsPolicy payments;
    private final CountryConfigClient countries;
    private final PlaceReadModelRepository placeReadModelRepository;
    private final ExperienceCatalogClient experienceCatalog;
    /**
     * Les offres reservables, quand le creneau en vient (P5).
     *
     * <p>Facultative : les creneaux libres et les creneaux d'experience n'ont pas
     * d'offre, et gardent exactement leur comportement, prix compris.</p>
     */
    private final com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferRepository offers;

    public BookingApplicationService(
            ActivitySlotRepository s,
            BookingRepository b,
            PaymentSagaRepository g,
            CommandReceiptRepository r,
            BookingHistoryRepository h,
            BookingOutboxPort o,
            BookingReferenceGenerator ref
    ) {
        this(s, b, g, r, h, o, ref, null, null, null, null, null);
    }

    public BookingApplicationService(
            ActivitySlotRepository s,
            BookingRepository b,
            PaymentSagaRepository g,
            CommandReceiptRepository r,
            BookingHistoryRepository h,
            BookingOutboxPort o,
            BookingReferenceGenerator ref,
            PlaceReadModelRepository placeReadModelRepository
    ) {
        this(s, b, g, r, h, o, ref, null, placeReadModelRepository, null, null, null);
    }

    public BookingApplicationService(
            ActivitySlotRepository s, BookingRepository b, PaymentSagaRepository g, CommandReceiptRepository r,
            BookingHistoryRepository h, BookingOutboxPort o, BookingReferenceGenerator ref,
            CountryConfigClient countries, PlaceReadModelRepository placeReadModelRepository) {
        this(s, b, g, r, h, o, ref, countries, placeReadModelRepository, null, null, null);
    }

    /**
     * Forme a douze arguments, sans {@link PaymentsPolicy}.
     *
     * <p>R2 lot B : conservee pour que les tests existants compilent sans modification --
     * plusieurs d'entre eux construisent ce service a la main. Elle choisit
     * <strong>explicitement</strong> {@code new PaymentsPolicy(true)}, pour conserver a ces
     * tests le sens qu'ils avaient avant R2 : ils decrivent le parcours payant, et c'est
     * bien ce parcours qu'ils doivent continuer a verifier.</p>
     *
     * <p>Ce choix ne touche pas la production : Spring n'appelle que le constructeur annote
     * {@code @Autowired}, qui recoit le drapeau reel. Et dans ce constructeur-la, un
     * {@code null} vaut « paiements fermes » — le sens sur de l'erreur.</p>
     */
    public BookingApplicationService(
            ActivitySlotRepository s,
            BookingRepository b,
            PaymentSagaRepository g,
            CommandReceiptRepository r,
            BookingHistoryRepository h,
            BookingOutboxPort o,
            BookingReferenceGenerator ref,
            CountryConfigClient countries,
            PlaceReadModelRepository placeReadModelRepository,
            ExperienceCatalogClient experienceCatalog,
            PartnerStatusGuard partnerStatus,
            com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferRepository offers
    ) {
        this(s, b, g, r, h, o, ref, countries, placeReadModelRepository, experienceCatalog,
                partnerStatus, offers, new PaymentsPolicy(true));
    }

    @Autowired
    public BookingApplicationService(
            ActivitySlotRepository s,
            BookingRepository b,
            PaymentSagaRepository g,
            CommandReceiptRepository r,
            BookingHistoryRepository h,
            BookingOutboxPort o,
            BookingReferenceGenerator ref,
            @Autowired(required = false) CountryConfigClient countries,
            @Autowired(required = false) PlaceReadModelRepository placeReadModelRepository,
            @Autowired(required = false) ExperienceCatalogClient experienceCatalog,
            @Autowired(required = false) PartnerStatusGuard partnerStatus,
            @Autowired(required = false)
            com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferRepository offers,
            // R2 lot B. Optionnel comme les cinq collaborateurs qui precedent : les
            // constructeurs courts de ce fichier, qui servent aux tests, passent null.
            // Un null vaut alors « paiements fermes » -- le sens sur de l'erreur.
            @Autowired(required = false) PaymentsPolicy payments
    ) {
        this.payments = payments != null ? payments : new PaymentsPolicy(false);
        this.offers = offers;
        this.partnerStatus = partnerStatus;
        this.slots = s;
        this.bookings = b;
        this.sagas = g;
        this.receipts = r;
        this.history = h;
        this.outbox = o;
        this.references = ref;
        this.countries = countries;
        this.placeReadModelRepository = placeReadModelRepository;
        this.experienceCatalog = experienceCatalog;
    }

    @Transactional
    public SlotView createSlot(CreateSlot c, String actor, String correlation) {
        if (!c.startsAt().isAfter(Instant.now())) {
            throw new BookingException("INVALID_SLOT", "Slot must start in the future");
        }
        if (c.isPaid() && (c.amount() == null || c.amount().signum() <= 0 || c.currency() == null || c.currency().isBlank())) {
            throw new BookingException("INVALID_ACTIVITY_PRICING", "A paid activity requires a positive amount and currency");
        }
        if (c.placeId() != null) {
            if (placeReadModelRepository == null
                    || placeReadModelRepository.findByPlaceIdAndActiveTrue(c.placeId()).isEmpty()) {
                throw new BookingException("INVALID_PLACE", "Le lieu spécifié est introuvable ou inactif");
            }
        }
        validate(c.countryCode(), CountryFeature.BOOKING);
        var slot = slots.save(ActivitySlotEntity.create(
                c.activityId(),
                actor,
                c.startsAt(),
                c.endsAt(),
                c.capacity(),
                c.isPaid(),
                c.amount(),
                c.currency(),
                c.countryCode(),
                c.placeId()
        ));
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("slotId", slot.getId());
        p.put("activityId", slot.getActivityId());
        p.put("placeId", slot.getPlaceId());
        p.put("ownerUserId", actor);
        p.put("startsAt", slot.getStartsAt());
        p.put("countryCode", slot.getCountryCode());
        outbox.append(BOOKING_EVENTS, "booking.slot.created", slot.getId().toString(), correlation, p);
        return slotView(slot);
    }

    @Transactional
    public SlotView createExperienceSlot(CreateExperienceSlot command, String actor, String correlation) {
        if (!command.startsAt().isAfter(Instant.now()) || !command.endsAt().isAfter(command.startsAt())) {
            throw new BookingException("INVALID_SLOT", "Le creneau d'experience doit etre futur et avoir une fin posterieure au debut");
        }
        if (experienceCatalog == null) {
            throw new BookingException("EXPERIENCE_CATALOG_UNAVAILABLE", "Le catalogue des experiences est indisponible");
        }
        ExperienceCatalogClient.CanonicalExperience experience = experienceCatalog.requireExperience(command.experienceId());
        experienceCatalog.requirePartnerOwner(experience.ownerId(), actor);
        if (experience.capacityMax() != null && command.capacity() > experience.capacityMax()) {
            throw new BookingException("EXPERIENCE_CAPACITY_EXCEEDED", "La capacite du creneau depasse la capacite canonique de l'experience");
        }
        if (experience.capacityMin() != null && command.capacity() < experience.capacityMin()) {
            throw new BookingException("EXPERIENCE_CAPACITY_TOO_LOW", "La capacite du creneau est inferieure au minimum canonique de l'experience");
        }
        validate(experience.countryCode(), CountryFeature.BOOKING);
        ActivitySlotEntity slot = slots.save(ActivitySlotEntity.create(command.experienceId(), ActivityType.EXPERIENCE,
                actor, command.startsAt(), command.endsAt(), command.capacity(), experience.price().signum() > 0,
                experience.price(), experience.currency(), experience.countryCode(), experience.placeId()));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("slotId", slot.getId());
        payload.put("activityId", slot.getActivityId());
        payload.put("activityType", slot.getActivityType().name());
        payload.put("ownerUserId", actor);
        payload.put("startsAt", slot.getStartsAt());
        payload.put("countryCode", slot.getCountryCode());
        outbox.append(BOOKING_EVENTS, "booking.experience-slot.created", slot.getId().toString(), correlation, payload);
        return slotView(slot);
    }

    @Transactional
    public void closeSlot(UUID id, String actor, String correlation, boolean admin) {
        var slot = slots.findLocked(id).orElseThrow(() -> new NoSuchElementException("Slot not found"));
        requireSlotOwner(slot, actor, admin);
        slot.close();
        slots.save(slot);
        outbox.append(BOOKING_EVENTS, "booking.slot.closed", id.toString(), correlation, Map.of("slotId", id, "activityId", slot.getActivityId()));
    }

    @Transactional(readOnly = true)
    public List<SlotView> availability(String activity) {
        return slots.findVisibleByActivityId(activity, Instant.now()).stream().map(this::slotView).toList();
    }

    @Transactional(readOnly = true)
    public Page<SlotView> listActivities(UUID placeId, Pageable pageable) {
        if (placeId != null) {
            return slots.findVisibleByPlaceIdAfter(placeId, Instant.now(), pageable).map(this::slotView);
        }
        return slots.findVisibleAfter(Instant.now(), pageable).map(this::slotView);
    }

    @Transactional
    public BookingView create(String user, CreateBooking c, String key, String correlation) {
        return create(user, c, key, correlation, null);
    }

    @Transactional
    public BookingView create(String user, CreateBooking c, String key, String correlation, String accountCountryCode) {
        String operation = "CREATE:" + c.slotId();
        var replay = receipts.findByKeyAndUserIdAndOperation(key, user, operation);
        if (replay.isPresent()) return bookingView(replay.get().getBooking());
        var slot = slots.findLocked(c.slotId()).orElseThrow(() -> new NoSuchElementException("Slot not found"));
        // Aucune nouvelle reservation chez un partenaire suspendu, meme depuis une page deja ouverte.
        if (partnerStatus != null) partnerStatus.requireSellableOwner(slot.getOwnerUserId());
        validate(slot.getCountryCode(), CountryFeature.BOOKING);
        String operator = null;
        String phoneNumber = null;
        String paymentCountryCode = null;
        // Un creneau d'offre gratuite est marque `isPaid` par le prix de l'offre ; ce
        // qui decide, c'est le montant reellement du — l'acompte d'une table gratuite
        // vaut zero, et aucun moyen de paiement n'est alors demande.
        boolean paymentExpected = slot.isPaid() && amountDueFor(slot, c.quantity()).signum() > 0;
        if (paymentExpected) {
            operator = validatedOperator(c.operator());
            phoneNumber = validatedPhoneNumber(c.phoneNumber());
            paymentCountryCode = requiredPaymentCountryCode(accountCountryCode);
        }
        slot.reserve(c.quantity());
        slots.save(slot);
        var booking = bookings.save(newBooking(slot, user, c, operator, phoneNumber, paymentCountryCode));
        if (booking.getPaymentStatus() != PaymentStatus.NOT_REQUIRED) validate(booking.getCountryCode(), CountryFeature.PAYMENTS);
        history.save(new BookingHistoryEntity(booking.getId(), user, "CREATED", "quantity=" + c.quantity()));
        outbox.append(BOOKING_EVENTS, "booking.created", booking.getId().toString(), correlation, payload(booking));
        if (booking.getPaymentStatus() == PaymentStatus.NOT_REQUIRED) {
            booking.confirm();
            bookings.save(booking);
            history.save(new BookingHistoryEntity(booking.getId(), user, "CONFIRMED", "Free booking"));
            domainEvent("booking.confirmed", booking, correlation);
        } else {
            var saga = sagas.save(PaymentSagaEntity.authorization(booking));
            Map<String, Object> paymentCommand = new LinkedHashMap<>();
            paymentCommand.put("sagaId", saga.getId());
            paymentCommand.put("sourceType", "BOOKING");
            paymentCommand.put("sourceId", booking.getId());
            paymentCommand.put("userId", user);
            paymentCommand.put("partnerId", slot.getOwnerUserId());
            paymentCommand.put("amount", booking.getTotalAmount());
            paymentCommand.put("currency", booking.getCurrency());
            paymentCommand.put("operator", booking.getPaymentOperator());
            paymentCommand.put("phoneNumber", booking.getPaymentPhoneNumber());
            paymentCommand.put("country", booking.getPaymentCountryCode());
            paymentCommand.put("idempotencyKey", "booking:" + booking.getId() + ":authorize");
            outbox.append(PAYMENT_COMMANDS, "payment.authorization.requested", booking.getId().toString(), correlation, paymentCommand);
        }
        receipts.save(new CommandReceiptEntity(key, user, operation, booking));
        return bookingView(booking);
    }

    /**
     * La reservation a enregistrer.
     *
     * <p>Pour un creneau d'offre reservable, le montant est <strong>calcule depuis
     * l'offre</strong> — prix total d'une activite, acompte d'une table — et les
     * conditions d'annulation et de retard y sont recopiees. Pour un creneau libre ou
     * d'experience, rien ne change : le prix du creneau fait foi.</p>
     */
    private BookingEntity newBooking(ActivitySlotEntity slot, String user, CreateBooking c, String operator,
            String phoneNumber, String paymentCountryCode) {
        var offer = slot.getOfferId() == null || offers == null
                ? null : offers.findById(slot.getOfferId()).orElse(null);
        if (offer == null) {
            return BookingEntity.pending(uniqueReference(), user, slot, c.quantity(), operator, phoneNumber,
                    paymentCountryCode);
        }
        if (c.quantity() > offer.getMaxPartySize()) {
            throw new BookingException("BOOKING_PARTY_TOO_LARGE",
                    "Au maximum " + offer.getMaxPartySize() + " personnes par reservation", 409,
                    Map.of("maxPartySize", offer.getMaxPartySize()));
        }
        // R2 lot B : `amountFor` reste le montant BRUT de l'offre -- le partenaire doit
        // continuer a le voir. `payments.amountDue` est ce que l'acheteur avance vraiment,
        // donc zero tant que les paiements sont fermes. Le QR, le delai d'annulation et la
        // tolerance de retard sont inchanges : ce n'est pas le paiement qui les portait.
        return BookingEntity.pendingForOffer(uniqueReference(), user, slot, c.quantity(),
                payments.amountDue(offer.amountFor(c.quantity())),
                offer.getId(), offer.getKind(), offer.getUnitPrice(),
                offer.getDepositRate(), offer.getCancellationWindow(), offer.getLateToleranceMinutes(),
                operator, phoneNumber, paymentCountryCode);
    }

    @Transactional
    public BookingView cancel(String actor, UUID id, String reason, String key, String correlation, boolean privileged) {
        String operation = "CANCEL:" + id;
        var replay = receipts.findByKeyAndUserIdAndOperation(key, actor, operation);
        if (replay.isPresent()) return bookingView(replay.get().getBooking());
        var booking = lockedOwned(actor, id, privileged);
        boolean authorizationPending = booking.getPaymentStatus() == PaymentStatus.AUTHORIZATION_PENDING;
        booking.cancelWithoutAutomaticRefund(reason);
        bookings.save(booking);
        var slot = slots.findLocked(booking.getSlot().getId()).orElseThrow();
        slot.release(booking.getQuantity());
        slots.save(slot);
        history.save(new BookingHistoryEntity(id, actor, "CANCELLED", reason));
        if (authorizationPending) {
            var saga = sagas.findByBookingId(id).orElseThrow(() -> new BookingException("PAYMENT_SAGA_NOT_FOUND", "Payment saga not found"));
            saga.cancellationRequested();
            sagas.save(saga);
            outbox.append(PAYMENT_COMMANDS, "payment.authorization.cancel.requested", id.toString(), correlation, Map.of("sagaId", saga.getId(), "sourceType", "BOOKING", "sourceId", id, "idempotencyKey", "booking:" + id + ":cancel-authorization"));
        }
        domainEvent("booking.cancelled", booking, correlation);
        receipts.save(new CommandReceiptEntity(key, actor, operation, booking));
        return bookingView(booking);
    }

    @Transactional
    public BookingView complete(String actor, UUID id, String key, String correlation, boolean admin) {
        String operation = "COMPLETE:" + id;
        var replay = receipts.findByKeyAndUserIdAndOperation(key, actor, operation);
        if (replay.isPresent()) return bookingView(replay.get().getBooking());
        var booking = bookings.findLocked(id).orElseThrow(() -> new NoSuchElementException("Booking not found"));
        requireSlotOwner(booking.getSlot(), actor, admin);
        if (Instant.now().isBefore(booking.getSlot().getEndsAt())) throw new BookingException("ACTIVITY_NOT_ENDED", "Activity has not ended yet");
        booking.complete();
        bookings.save(booking);
        history.save(new BookingHistoryEntity(id, actor, "COMPLETED", "Activity completed"));
        domainEvent("booking.completed", booking, correlation);
        receipts.save(new CommandReceiptEntity(key, actor, operation, booking));
        return bookingView(booking);
    }

    @Transactional
    public void paymentAuthorized(UUID eventId, UUID bookingId, String paymentId, String correlation) {
        var booking = bookings.findLocked(bookingId).orElseThrow(() -> new NoSuchElementException("Booking not found"));
        var saga = sagas.findByBookingId(bookingId).orElseThrow();
        if (booking.getStatus() == BookingStatus.CANCELLED && booking.getPaymentStatus() == PaymentStatus.AUTHORIZATION_PENDING) {
            saga.authorized(paymentId);
            booking.authorizationAfterCancellationWithoutRefund();
            sagas.save(saga);
            bookings.save(booking);
            history.save(new BookingHistoryEntity(bookingId, "payment-service", "LATE_PAYMENT_AUTHORIZED_NO_AUTO_REFUND", "Cancelled bookings require manual refund review"));
            // L'argent est pris, mais la capacite du creneau a ete rendue : la
            // reservation n'est pas confirmee. Remboursement manuel en V1.
            // Aucun numero de telephone dans cette trace.
            log.error("event=BOOKING_PAYMENT_WITHOUT_SLOT bookingId={} paymentId={} quantity={} "
                    + "amount={} {} correlationId={} action=MANUAL_REFUND_REQUIRED",
                    bookingId, paymentId, booking.getQuantity(), booking.getTotalAmount(),
                    booking.getCurrency(), correlation);
            outbox.append(BOOKING_EVENTS, "booking.refund_required", bookingId.toString(), correlation,
                    Map.of("sourceType", "BOOKING", "sourceId", bookingId, "paymentId", paymentId,
                            "amount", booking.getTotalAmount(), "currency", booking.getCurrency(),
                            "reason", "SLOT_CAPACITY_RELEASED"));
            return;
        }
        if (booking.getStatus() != BookingStatus.PENDING) return;
        saga.authorized(paymentId);
        booking.confirm();
        sagas.save(saga);
        bookings.save(booking);
        history.save(new BookingHistoryEntity(bookingId, "payment-service", "PAYMENT_AUTHORIZED", "paymentId=" + paymentId));
        domainEvent("booking.confirmed", booking, correlation);
    }

    @Transactional
    public void paymentFailed(UUID eventId, UUID bookingId, String reason, String correlation) {
        var booking = bookings.findLocked(bookingId).orElseThrow(() -> new NoSuchElementException("Booking not found"));
        var saga = sagas.findByBookingId(bookingId).orElseThrow();
        if (booking.getStatus() == BookingStatus.CANCELLED && booking.getPaymentStatus() == PaymentStatus.AUTHORIZATION_PENDING) {
            saga.failed(reason);
            booking.paymentFailedAfterCancellation(reason);
            sagas.save(saga);
            bookings.save(booking);
            history.save(new BookingHistoryEntity(bookingId, "payment-service", "CANCELLED_AUTHORIZATION_FAILED", reason));
            return;
        }
        if (booking.getStatus() != BookingStatus.PENDING) return;
        saga.failed(reason);
        booking.paymentFailed(reason);
        var slot = slots.findLocked(booking.getSlot().getId()).orElseThrow();
        slot.release(booking.getQuantity());
        sagas.save(saga);
        bookings.save(booking);
        slots.save(slot);
        history.save(new BookingHistoryEntity(bookingId, "payment-service", "PAYMENT_FAILED", reason));
        domainEvent("booking.cancelled", booking, correlation);
    }

    @Transactional
    public void paymentRefunded(UUID eventId, UUID bookingId, String correlation) {
        var booking = bookings.findLocked(bookingId).orElseThrow(() -> new NoSuchElementException("Booking not found"));
        var saga = sagas.findByBookingId(bookingId).orElseThrow();
        if (saga.getStatus() == SagaStatus.REFUNDED) return;
        booking.refunded();
        saga.refunded();
        bookings.save(booking);
        sagas.save(saga);
        history.save(new BookingHistoryEntity(bookingId, "payment-service", "PAYMENT_REFUNDED", "Refund confirmed"));
        domainEvent("booking.refunded", booking, correlation);
    }

    /**
     * « Mes reservations » (F3.1, preuve P6).
     *
     * <p><strong>Ce que la carte montrait.</strong> « Reference activite :
     * 271be567-… » au lieu du nom, et « Total : 0 XAF » pour une offre a 2 500 FCFA
     * par personne et trois participants. Le premier parce que la vue ne portait que
     * {@code activityId} ; le second parce que {@code totalAmount} est ce qui est du
     * EN LIGNE, et qu'il vaut zero tant que les paiements sont fermes.</p>
     *
     * <p><strong>Une seule requete de plus.</strong> Le titre, le lieu et la
     * couverture viennent d'une projection pour TOUTE la page. Les lire par
     * reservation donnerait vingt requetes pour vingt lignes -- le defaut de latence
     * que F0.2 a corrige ailleurs, et qu'il n'est pas question de reintroduire.</p>
     */
    @Transactional(readOnly = true)
    public Page<BookingView> mine(String user, Pageable pageable) {
        var safe = org.springframework.data.domain.PageRequest.of(Math.max(0, pageable.getPageNumber()),
                Math.max(1, Math.min(pageable.getPageSize(), 100)), pageable.getSort());
        // F3.1 : les prochaines d'abord, puis le passe du plus recent au plus ancien.
        var page = bookings.findMineUpcomingFirst(user, java.time.Instant.now(), safe);
        var cards = offerCards(page.getContent());
        return page.map(booking -> bookingView(booking, cards.get(booking.getOfferId())));
    }

    /**
     * Le titre, le lieu et la couverture des offres de ces reservations (F3.1).
     *
     * <p>Une liste sans offre ne declenche aucune requete : {@code IN ()} est
     * invalide en SQL, et une reservation d'activite n'a pas d'offre.</p>
     *
     * <p>Les colonnes sont lues par POSITION, dans l'ordre du {@code SELECT} de
     * {@code findCardFieldsByIds}. Un type inattendu est traite comme absent plutot
     * que de faire echouer la page entiere : une carte sans couverture reste une
     * carte lisible.</p>
     */
    private java.util.Map<UUID, OfferCard> offerCards(java.util.List<BookingEntity> page) {
        java.util.List<UUID> ids = page.stream()
                .map(BookingEntity::getOfferId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return java.util.Map.of();
        }
        java.util.Map<UUID, OfferCard> byId = new java.util.HashMap<>();
        for (Object[] row : offers.findCardFieldsByIds(ids)) {
            if (row == null || row.length < 4 || !(row[0] instanceof UUID offerId)) {
                continue;
            }
            byId.put(offerId, new OfferCard(
                    row[1] instanceof String title ? title : null,
                    row[2] instanceof String place ? place : null,
                    row[3] instanceof UUID cover ? cover : null));
        }
        return byId;
    }

    /** Ce qu'une carte de reservation ajoute a la vue (F3.1). */
    private record OfferCard(String title, String locationName, UUID coverMediaId) {}

    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<BookingView> partnerMine(String owner, org.springframework.data.domain.Pageable pageable) {
        var safe = org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), 100));
        return bookings.findBySlotOwnerUserIdOrderByCreatedAtDesc(owner, safe).map(this::bookingView);
    }

    @Transactional(readOnly = true)
    public BookingView get(String actor, UUID id, boolean privileged) {
        return bookingView(owned(actor, id, privileged));
    }

    @Transactional(readOnly = true)
    public List<HistoryView> history(String actor, UUID id, boolean privileged) {
        owned(actor, id, privileged);
        return history.findByBookingIdOrderByOccurredAtAsc(id).stream().map(h -> new HistoryView(h.getId(), h.getAction(), h.getDetails(), h.getOccurredAt())).toList();
    }

    private BookingEntity lockedOwned(String actor, UUID id, boolean privileged) {
        var b = bookings.findLocked(id).orElseThrow(() -> new NoSuchElementException("Booking not found"));
        if (!privileged && !b.getUserId().equals(actor) && !b.getSlot().getOwnerUserId().equals(actor)) throw new BookingException("BOOKING_FORBIDDEN", "Booking is not accessible");
        return b;
    }

    private BookingEntity owned(String actor, UUID id, boolean privileged) {
        var b = bookings.findDetailedById(id).orElseThrow(() -> new NoSuchElementException("Booking not found"));
        if (!privileged && !b.getUserId().equals(actor) && !b.getSlot().getOwnerUserId().equals(actor)) throw new BookingException("BOOKING_FORBIDDEN", "Booking is not accessible");
        return b;
    }

    private void requireSlotOwner(ActivitySlotEntity slot, String actor, boolean admin) {
        if (!admin && !slot.getOwnerUserId().equals(actor)) throw new BookingException("BOOKING_FORBIDDEN", "Activity slot belongs to another partner");
    }

    private void requestRefund(BookingEntity booking, String correlation) {
        var saga = sagas.findByBookingId(booking.getId()).orElseThrow(() -> new BookingException("PAYMENT_SAGA_NOT_FOUND", "Payment saga not found"));
        saga.refundRequested();
        sagas.save(saga);
        outbox.append(PAYMENT_COMMANDS, "payment.refund.requested", booking.getId().toString(), correlation, Map.of("sagaId", saga.getId(), "sourceType", "BOOKING", "sourceId", booking.getId(), "paymentId", saga.getPaymentId(), "amount", booking.getTotalAmount(), "currency", booking.getCurrency(), "idempotencyKey", "booking:" + booking.getId() + ":refund"));
    }

    /**
     * Le montant du pour ce groupe : celui de l'offre, sinon celui du creneau.
     *
     * <p>R2 lot B : les DEUX sources passent par {@code payments.amountDue}. Les creneaux
     * d'avant P5 n'ont pas d'offre et tombent sur le second chemin ; poser la decision
     * dans l'entite n'aurait couvert que le premier.</p>
     */
    private java.math.BigDecimal amountDueFor(ActivitySlotEntity slot, int partySize) {
        if (slot.getOfferId() != null && offers != null) {
            var offer = offers.findById(slot.getOfferId()).orElse(null);
            if (offer != null) {
                return payments.amountDue(offer.amountFor(partySize));
            }
        }
        return payments.amountDue(
                slot.getUnitPrice().multiply(java.math.BigDecimal.valueOf(partySize)));
    }

    private String uniqueReference() {
        for (int i = 0; i < 5; i++) {
            String ref = references.next();
            if (bookings.findByReference(ref).isEmpty()) return ref;
        }
        throw new IllegalStateException("Cannot generate booking reference");
    }

    private void domainEvent(String type, BookingEntity b, String correlation) {
        outbox.append(BOOKING_EVENTS, type, b.getId().toString(), correlation, payload(b));
    }

    private Map<String, Object> payload(BookingEntity b) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("bookingId", b.getId());
        p.put("userId", b.getUserId());
        p.put("activityId", b.getActivityId());
        p.put("activityType", b.getActivityType().name());
        p.put("slotId", b.getSlot().getId());
        p.put("placeId", b.getSlot().getPlaceId());
        p.put("ownerUserId", b.getSlot().getOwnerUserId());
        p.put("startsAt", b.getSlot().getStartsAt());
        p.put("endsAt", b.getSlot().getEndsAt());
        p.put("quantity", b.getQuantity());
        p.put("amount", b.getTotalAmount());
        p.put("currency", b.getCurrency());
        p.put("countryCode", b.getCountryCode());
        p.put("status", b.getStatus().name());
        p.put("paymentStatus", b.getPaymentStatus().name());
        return p;
    }

    private void validate(String country, CountryFeature feature) {
        if (countries == null) return;
        if (country == null || country.isBlank()) throw new BookingException("COUNTRY_REQUIRED", "A country is required");
        try {
            countries.validateFeature(country, feature);
        } catch (CountryConfigClient.CountryConfigException e) {
            throw new BookingException("COUNTRY_CONFIGURATION_REJECTED", e.getMessage());
        }
    }

    private String validatedOperator(String operator) {
        if (operator == null || !MOBILE_MONEY_OPERATORS.contains(operator.trim().toLowerCase(Locale.ROOT))) {
            throw new BookingException("PAYMENT_OPERATOR_REQUIRED", "A supported mobile money operator is required for a paid activity");
        }
        return operator.trim().toLowerCase(Locale.ROOT);
    }

    private String validatedPhoneNumber(String phoneNumber) {
        if (phoneNumber == null || !phoneNumber.matches("\\+[1-9]\\d{1,14}")) {
            throw new BookingException("PAYMENT_PHONE_REQUIRED", "A valid E.164 mobile money phone number is required for a paid activity");
        }
        return phoneNumber;
    }

    private String validatedCountryCode(String countryCode) {
        if (countryCode == null || !countryCode.matches("[A-Z]{2}")) {
            throw new BookingException("PAYMENT_COUNTRY_REQUIRED", "The account country is required for a paid activity");
        }
        return countryCode;
    }

    private String requiredPaymentCountryCode(String countryCode) {
        if (countryCode == null || countryCode.isBlank()) {
            throw new BookingException("TOKEN_REFRESH_REQUIRED", "Refresh the session before retrying this payment");
        }
        return validatedCountryCode(countryCode);
    }

    private SlotView slotView(ActivitySlotEntity s) {
        return new SlotView(
                s.getId(),
                s.getActivityId(),
                s.getPlaceId(),
                s.getStartsAt(),
                s.getEndsAt(),
                s.getCapacity(),
                s.getReservedCount(),
                s.available(),
                s.getUnitPrice(),
                s.getCurrency(),
                s.getCountryCode(),
                s.getStatus(),
                s.isPaid(),
                s.getAmount(),
                s.getActivityType()
        );
    }

    /**
     * La vue d'une reservation, conditions copiees comprises.
     *
     * <p>{@code cancellationDeadline} vient de la reservation elle-meme
     * ({@link BookingEntity#cancellationDeadline()}) : l'ecran annonce l'effet d'une
     * annulation sans redériver le delai, et une reservation d'avant P5 rend simplement
     * {@code null}.</p>
     */
    private BookingView bookingView(BookingEntity b) {
        return bookingView(b, null);
    }

    /**
     * La meme vue, decoree de la carte de son offre (F3.1).
     *
     * <p>{@code card} nul sur les chemins unitaires -- une annulation, une
     * confirmation -- qui n'affichent pas de carte : les quatre champs y sont nuls,
     * et aucune requete n'est faite pour rien.</p>
     */
    private BookingView bookingView(BookingEntity b, OfferCard card) {
        return new BookingView(b.getId(), b.getReference(), b.getUserId(), b.getActivityId(), b.getSlot().getId(), b.getQuantity(), b.getUnitPrice(), b.getTotalAmount(), b.getCurrency(), b.getCountryCode(), b.getStatus(), b.getPaymentStatus(), b.getCancellationReason(), b.getCreatedAt(), b.getConfirmedAt(), b.getCancelledAt(), b.getCompletedAt(), b.getActivityType(), false,
                b.getOfferId(), b.getOfferKind(), b.getDepositRate(), b.getCancellationWindow(),
                b.getLateToleranceMinutes(), b.getSlotStartsAt(), b.cancellationDeadline(),
                b.getAmountRetained(), b.getCheckedInAt(),
                b.getCheckedInCount(),
                card == null ? null : card.title(),
                card == null ? null : card.locationName(),
                card == null ? null : card.coverMediaId(),
                amountDueOnSite(b));
    }

    /**
     * Ce qui reste a regler sur place : prix unitaire x participants (F3.1).
     *
     * <p>Calcule ICI, par le serveur, et jamais par le mobile : c'est la regle de
     * F3.1, et elle evite qu'un arrondi ou une devise differente apparaisse selon
     * l'appareil.</p>
     *
     * <p>Nul quand le prix unitaire est inconnu -- une reservation d'avant P5.
     * ZERO pour une offre gratuite, ce que l'ecran traduit par « Gratuit ».</p>
     */
    private static java.math.BigDecimal amountDueOnSite(BookingEntity b) {
        java.math.BigDecimal unit = b.getUnitPrice();
        if (unit == null) {
            return null;
        }
        return unit.multiply(java.math.BigDecimal.valueOf(Math.max(0, b.getQuantity())));
    }
}
