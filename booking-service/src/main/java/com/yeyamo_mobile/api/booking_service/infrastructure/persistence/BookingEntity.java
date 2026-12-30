package com.yeyamo_mobile.api.booking_service.infrastructure.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.yeyamo_mobile.api.booking_service.domain.ActivityType;
import com.yeyamo_mobile.api.booking_service.domain.BookingException;
import com.yeyamo_mobile.api.booking_service.domain.BookingStatus;
import com.yeyamo_mobile.api.booking_service.domain.CancellationWindow;
import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.domain.PaymentStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Duration;

@Entity
@Table(name = "bookings")
public class BookingEntity {
    @Id private UUID id;
    @Column(nullable = false, unique = true, length = 24) private String reference;
    @Column(name = "user_id", nullable = false, length = 120) private String userId;
    @Column(name = "activity_id", nullable = false, length = 120) private String activityId;
    @Enumerated(EnumType.STRING) @Column(name = "activity_type", nullable = false, length = 20) private ActivityType activityType = ActivityType.ACTIVITY;
    @ManyToOne(fetch = FetchType.EAGER, optional = false) @JoinColumn(name = "slot_id") private ActivitySlotEntity slot;
    @Column(nullable = false) private int quantity;
    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2) private BigDecimal unitPrice;
    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2) private BigDecimal totalAmount;
    @Column(nullable = false, length = 3) private String currency;
    @Column(name = "country_code", length = 2) private String countryCode;
    @Column(name = "payment_country_code", length = 2) private String paymentCountryCode;
    @Column(name = "payment_operator", length = 20) private String paymentOperator;
    @Column(name = "payment_phone_number", length = 16) private String paymentPhoneNumber;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private BookingStatus status;
    @Enumerated(EnumType.STRING) @Column(name = "payment_status", nullable = false, length = 30) private PaymentStatus paymentStatus;
    @Column(name = "cancellation_reason", length = 500) private String cancellationReason;

    // --------------------------------------------- P5 : conditions recopiees
    //
    // Les regles d'annulation et de retard sont celles **annoncees au moment de la
    // reservation**. Les lire sur l'offre les ferait changer sous les pieds de
    // l'acheteur des que le partenaire modifie son offre.
    @Column(name = "offer_id") private UUID offerId;
    @Enumerated(EnumType.STRING) @Column(name = "offer_kind", length = 20) private OfferKind offerKind;
    @Column(name = "deposit_rate") private Integer depositRate;
    @Enumerated(EnumType.STRING) @Column(name = "cancellation_window", length = 20)
    private CancellationWindow cancellationWindow;
    @Column(name = "late_tolerance_minutes") private Integer lateToleranceMinutes;
    @Column(name = "slot_starts_at") private Instant slotStartsAt;
    /** Ce qui reste acquis au partenaire : acompte garde, ou montant d'une absence. */
    @Column(name = "amount_retained", nullable = false, precision = 12, scale = 2)
    private BigDecimal amountRetained = BigDecimal.ZERO;
    @Column(name = "checked_in_at") private Instant checkedInAt;
    /**
     * Le nombre de personnes DEJA entrees (F3.2).
     *
     * <p>Zero pour une reservation jamais scannee ; egal a {@code quantity} pour
     * une reservation entierement entree. La migration V12 l'initialise a
     * {@code quantity} pour les reservations deja CHECKED_IN, sans quoi elles
     * autoriseraient N entrees de plus.</p>
     */
    @Column(name = "checked_in_count", nullable = false) private int checkedInCount;
    @Column(name = "attendance_marked_by", length = 120) private String attendanceMarkedBy;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "confirmed_at") private Instant confirmedAt;
    @Column(name = "cancelled_at") private Instant cancelledAt;
    @Column(name = "completed_at") private Instant completedAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Version private long version;

    public static BookingEntity pending(String reference, String user, ActivitySlotEntity slot, int quantity) {
        return pending(reference, user, slot, quantity, null, null, null);
    }

    public static BookingEntity pending(String reference, String user, ActivitySlotEntity slot, int quantity,
            String operator, String phoneNumber, String paymentCountryCode) {
        BookingEntity booking = new BookingEntity();
        booking.id = UUID.randomUUID();
        booking.reference = reference;
        booking.userId = user;
        booking.activityId = slot.getActivityId();
        booking.activityType = slot.getActivityType();
        booking.slot = slot;
        booking.quantity = quantity;
        booking.unitPrice = slot.getUnitPrice();
        booking.totalAmount = booking.unitPrice.multiply(BigDecimal.valueOf(quantity));
        booking.currency = slot.getCurrency();
        booking.countryCode = slot.getCountryCode();
        booking.paymentCountryCode = paymentCountryCode;
        booking.paymentOperator = operator;
        booking.paymentPhoneNumber = phoneNumber;
        booking.status = BookingStatus.PENDING;
        booking.paymentStatus = booking.totalAmount.signum() == 0 ? PaymentStatus.NOT_REQUIRED : PaymentStatus.AUTHORIZATION_PENDING;
        booking.createdAt = Instant.now();
        booking.updatedAt = booking.createdAt;
        return booking;
    }

    /**
     * Une reservation sur une offre reservable.
     *
     * <p>Le montant est <strong>calcule par le service</strong> depuis l'offre — prix
     * total d'une activite, acompte d'une table — et jamais lu dans la requete. Les
     * conditions sont recopiees ici et c'est cette copie que lisent l'annulation et le
     * retard.</p>
     */
    public static BookingEntity pendingForOffer(String reference, String user, ActivitySlotEntity slot,
            int partySize, BigDecimal amountDue, UUID offerId, OfferKind offerKind, BigDecimal unitPrice,
            Integer depositRate, CancellationWindow window, Integer lateToleranceMinutes,
            String operator, String phoneNumber, String paymentCountryCode) {
        BookingEntity booking = new BookingEntity();
        booking.id = UUID.randomUUID();
        booking.reference = reference;
        booking.userId = user;
        booking.activityId = slot.getActivityId();
        booking.activityType = slot.getActivityType();
        booking.slot = slot;
        booking.quantity = partySize;
        booking.unitPrice = unitPrice;
        booking.totalAmount = amountDue;
        booking.currency = slot.getCurrency();
        booking.countryCode = slot.getCountryCode();
        booking.paymentCountryCode = paymentCountryCode;
        booking.paymentOperator = operator;
        booking.paymentPhoneNumber = phoneNumber;
        booking.status = BookingStatus.PENDING;
        booking.paymentStatus = amountDue.signum() == 0
                ? PaymentStatus.NOT_REQUIRED : PaymentStatus.AUTHORIZATION_PENDING;
        booking.offerId = offerId;
        booking.offerKind = offerKind;
        booking.depositRate = depositRate;
        booking.cancellationWindow = window;
        booking.lateToleranceMinutes = lateToleranceMinutes;
        booking.slotStartsAt = slot.getStartsAt();
        booking.amountRetained = BigDecimal.ZERO.setScale(2);
        booking.createdAt = Instant.now();
        booking.updatedAt = booking.createdAt;
        return booking;
    }

    public void confirm() { require(BookingStatus.PENDING); status = BookingStatus.CONFIRMED; paymentStatus = totalAmount.signum() == 0 ? PaymentStatus.NOT_REQUIRED : PaymentStatus.AUTHORIZED; confirmedAt = Instant.now(); updatedAt = confirmedAt; }
    public void paymentFailed(String reason) { if (status != BookingStatus.PENDING) return; status = BookingStatus.CANCELLED; paymentStatus = PaymentStatus.FAILED; cancellationReason = reason; cancelledAt = Instant.now(); updatedAt = cancelledAt; }
    public void paymentFailedAfterCancellation(String reason) { if (status == BookingStatus.CANCELLED && paymentStatus == PaymentStatus.AUTHORIZATION_PENDING) { paymentStatus = PaymentStatus.FAILED; updatedAt = Instant.now(); } }
    public void authorizationAfterCancellation() { if (status != BookingStatus.CANCELLED || paymentStatus != PaymentStatus.AUTHORIZATION_PENDING) throw invalid(); paymentStatus = PaymentStatus.REFUND_PENDING; updatedAt = Instant.now(); }
    public void authorizationAfterCancellationWithoutRefund() { if (status != BookingStatus.CANCELLED || paymentStatus != PaymentStatus.AUTHORIZATION_PENDING) throw invalid(); paymentStatus = PaymentStatus.REFUND_NOT_REQUESTED; updatedAt = Instant.now(); }
    public void cancel(String reason) { if (status != BookingStatus.PENDING && status != BookingStatus.CONFIRMED) throw invalid(); boolean paid = paymentStatus == PaymentStatus.AUTHORIZED; status = BookingStatus.CANCELLED; paymentStatus = paid ? PaymentStatus.REFUND_PENDING : paymentStatus; cancellationReason = reason; cancelledAt = Instant.now(); updatedAt = cancelledAt; }
    /** Experience cancellation retains the settled payment; a separate support/refund workflow is required. */
    public void cancelWithoutAutomaticRefund(String reason) { if (status != BookingStatus.PENDING && status != BookingStatus.CONFIRMED) throw invalid(); boolean paid = paymentStatus == PaymentStatus.AUTHORIZED; status = BookingStatus.CANCELLED; paymentStatus = paid ? PaymentStatus.REFUND_NOT_REQUESTED : paymentStatus; cancellationReason = reason; cancelledAt = Instant.now(); updatedAt = cancelledAt; }
    // ------------------------------------------- P5 : annulation selon le delai

    /**
     * Annule dans le delai : la place est rendue et un remboursement integral est du.
     *
     * <p>Le remboursement est <strong>manuel</strong> en V1 :
     * {@code REFUND_REQUESTED} le dit et se filtre. Aucun appel au fournisseur de
     * paiement n'est fait ici.</p>
     */
    public void cancelInTime(String reason) {
        if (status != BookingStatus.PENDING && status != BookingStatus.CONFIRMED) throw invalid();
        boolean paid = paymentStatus == PaymentStatus.AUTHORIZED;
        status = BookingStatus.CANCELLED;
        if (paid) paymentStatus = PaymentStatus.REFUND_REQUESTED;
        cancellationReason = reason;
        cancelledAt = Instant.now();
        updatedAt = cancelledAt;
    }

    /**
     * Annule hors delai, pour une table : la place est rendue, l'acompte reste acquis.
     *
     * <p>L'etat de paiement ne change pas — l'argent est bien encaisse et le reste. La
     * retenue est inscrite pour que P6 la compte dans les revenus du partenaire sans
     * avoir a redériver la regle.</p>
     */
    public void cancelLate(String reason) {
        if (status != BookingStatus.PENDING && status != BookingStatus.CONFIRMED) throw invalid();
        status = BookingStatus.CANCELLED_LATE;
        if (paymentStatus == PaymentStatus.AUTHORIZED) amountRetained = totalAmount;
        cancellationReason = reason;
        cancelledAt = Instant.now();
        updatedAt = cancelledAt;
    }

    /**
     * Controle a l'entree, pour TOUT l'effectif.
     *
     * <p>Conservee pour la presence marquee a la main par le partenaire, qui ne
     * compte pas les personnes une a une. Elle delegue a l'entree partielle avec
     * le reste a entrer, pour qu'il n'existe qu'UNE seule ecriture du compteur.</p>
     */
    public void checkIn(String markedBy) {
        checkIn(remainingToCheckIn(), markedBy);
    }

    /**
     * Fait entrer {@code people} personnes, jamais plus que le reste (F3.2).
     *
     * <p><strong>Ce qui ne marchait pas.</strong> Cette methode etait
     * TOUT-OU-RIEN : le statut passait de CONFIRMED a CHECKED_IN pour la
     * reservation entiere, et un second scan rendait {@code ALREADY_CHECKED_IN}.
     * Une famille de trois dont deux arrivent en avance devait donc attendre, ou
     * bien tout faire entrer d'un coup sans que personne ne compte.</p>
     *
     * <p><strong>Le statut ne bascule qu'a la FIN.</strong> Tant qu'il reste du
     * monde, la reservation demeure CONFIRMED : c'est ce qui permet au scan
     * suivant de la retrouver. Elle passe CHECKED_IN quand le compteur atteint
     * l'effectif, et c'est la que `checkedInAt` est pose -- la date de l'entree
     * COMPLETE, celle qui a un sens pour le partenaire.</p>
     *
     * <p><strong>Le depassement est impossible par construction</strong> : le
     * nombre demande est borne par le reste, et la base porte la meme regle
     * ({@code ck_bookings_checked_in_count}) pour trancher si deux scans
     * concurrents passent le controle applicatif ensemble.</p>
     *
     * @param people le nombre de personnes a faire entrer, au moins 1
     * @return le nombre REELLEMENT entre, qui peut etre inferieur au demande
     * @throws IllegalStateException si la reservation n'est pas confirmee
     */
    public int checkIn(int people, String markedBy) {
        if (status != BookingStatus.CONFIRMED) throw invalid();
        int remaining = remainingToCheckIn();
        if (remaining <= 0) return 0;
        int entering = Math.max(1, Math.min(people, remaining));
        checkedInCount += entering;
        attendanceMarkedBy = markedBy;
        updatedAt = Instant.now();
        if (checkedInCount >= quantity) {
            status = BookingStatus.CHECKED_IN;
            checkedInAt = updatedAt;
        }
        return entering;
    }

    /** Combien de personnes peuvent encore entrer. Jamais negatif. */
    public int remainingToCheckIn() {
        return Math.max(0, quantity - checkedInCount);
    }

    /** Absent : le montant paye reste acquis au partenaire, sans remboursement. */
    public void markNoShow(String markedBy) {
        if (status != BookingStatus.CONFIRMED) throw invalid();
        status = BookingStatus.NO_SHOW;
        if (paymentStatus == PaymentStatus.AUTHORIZED) amountRetained = totalAmount;
        attendanceMarkedBy = markedBy;
        updatedAt = Instant.now();
    }

    /**
     * L'instant jusqu'auquel une annulation est sans perte.
     *
     * <p>Lu dans la <strong>copie</strong> des conditions. Sans copie — pour une
     * reservation d'avant P5 — il n'y a pas de delai : l'ancien comportement
     * s'applique.</p>
     */
    public Instant cancellationDeadline() {
        if (cancellationWindow == null || slotStartsAt == null) return null;
        return slotStartsAt.minus(cancellationWindow.duration());
    }

    /** L'instant au-dela duquel une absence peut etre constatee. */
    public Instant noShowThreshold() {
        if (slotStartsAt == null) return null;
        int tolerance = lateToleranceMinutes == null ? 0 : lateToleranceMinutes;
        return slotStartsAt.plus(Duration.ofMinutes(tolerance));
    }

    /** Vrai si un montant a ete encaisse pour cette reservation. */
    public boolean paid() {
        return totalAmount != null && totalAmount.signum() > 0
                && (paymentStatus == PaymentStatus.AUTHORIZED
                        || paymentStatus == PaymentStatus.REFUND_REQUESTED
                        || paymentStatus == PaymentStatus.REFUND_PENDING);
    }

    public void refunded() { if (status != BookingStatus.CANCELLED || paymentStatus != PaymentStatus.REFUND_PENDING) throw invalid(); paymentStatus = PaymentStatus.REFUNDED; updatedAt = Instant.now(); }
    public void complete() { require(BookingStatus.CONFIRMED); status = BookingStatus.COMPLETED; completedAt = Instant.now(); updatedAt = completedAt; }

    private void require(BookingStatus expected) { if (status != expected) throw invalid(); }
    private BookingException invalid() { return new BookingException("INVALID_BOOKING_TRANSITION", "Invalid booking state transition"); }

    public UUID getId() { return id; } public String getReference() { return reference; } public String getUserId() { return userId; }
    public String getActivityId() { return activityId; } public ActivityType getActivityType() { return activityType; }
    public ActivitySlotEntity getSlot() { return slot; } public int getQuantity() { return quantity; } public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getTotalAmount() { return totalAmount; } public String getCurrency() { return currency; } public String getCountryCode() { return countryCode; }
    public String getPaymentCountryCode() { return paymentCountryCode; } public String getPaymentOperator() { return paymentOperator; }
    public String getPaymentPhoneNumber() { return paymentPhoneNumber; } public BookingStatus getStatus() { return status; }
    public PaymentStatus getPaymentStatus() { return paymentStatus; } public String getCancellationReason() { return cancellationReason; }
    public Instant getCreatedAt() { return createdAt; } public Instant getConfirmedAt() { return confirmedAt; }
    public Instant getCancelledAt() { return cancelledAt; } public Instant getCompletedAt() { return completedAt; }
    public UUID getOfferId() { return offerId; } public OfferKind getOfferKind() { return offerKind; }
    public Integer getDepositRate() { return depositRate; }
    public CancellationWindow getCancellationWindow() { return cancellationWindow; }
    public Integer getLateToleranceMinutes() { return lateToleranceMinutes; }
    public Instant getSlotStartsAt() { return slotStartsAt; }
    public BigDecimal getAmountRetained() { return amountRetained == null ? BigDecimal.ZERO : amountRetained; }
    public Instant getCheckedInAt() { return checkedInAt; }
    public int getCheckedInCount() { return checkedInCount; }
    public String getAttendanceMarkedBy() { return attendanceMarkedBy; }
}
