package com.yeyamo_mobile.api.booking_service.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import com.yeyamo_mobile.api.booking_service.domain.*;
import jakarta.validation.constraints.*;

public final class BookingDtos {

    private BookingDtos() {}

    public record CreateSlot(
            @NotBlank String activityId,
            UUID placeId,
            @NotNull Instant startsAt,
            @NotNull Instant endsAt,
            @Positive int capacity,
            @NotNull @PositiveOrZero BigDecimal unitPrice,
            @Pattern(regexp = "[A-Za-z]{3}") String currency,
            @Pattern(regexp = "[A-Z]{2}") String countryCode,
            boolean isPaid,
            BigDecimal amount
    ) {
        public CreateSlot(String activityId, UUID placeId, Instant startsAt, Instant endsAt, int capacity, BigDecimal unitPrice, String currency, String countryCode) {
            this(activityId, placeId, startsAt, endsAt, capacity, unitPrice, currency, countryCode, unitPrice != null && unitPrice.signum() > 0, unitPrice);
        }

        public CreateSlot(String activityId, Instant startsAt, Instant endsAt, int capacity, BigDecimal unitPrice, String currency) {
            this(activityId, null, startsAt, endsAt, capacity, unitPrice, currency, null, unitPrice != null && unitPrice.signum() > 0, unitPrice);
        }

        public CreateSlot(String activityId, Instant startsAt, Instant endsAt, int capacity, BigDecimal unitPrice, String currency, String countryCode) {
            this(activityId, null, startsAt, endsAt, capacity, unitPrice, currency, countryCode, unitPrice != null && unitPrice.signum() > 0, unitPrice);
        }
    }

    public record CreateBooking(
            @NotNull UUID slotId,
            @Positive int quantity,
            String operator,
            String phoneNumber
    ) {
        public CreateBooking(UUID slotId, int quantity) {
            this(slotId, quantity, null, null);
        }
    }

    /** Partner-side command. Price, currency, place and country come from catalog, never this request. */
    public record CreateExperienceSlot(
            @NotBlank String experienceId,
            @NotNull Instant startsAt,
            @NotNull Instant endsAt,
            @Positive int capacity
    ) { }

    public record CancelBooking(
            @NotBlank @Size(max = 500) String reason
    ) {}

    public record SlotView(
            UUID id,
            String activityId,
            UUID placeId,
            Instant startsAt,
            Instant endsAt,
            int capacity,
            int reserved,
            int available,
            BigDecimal unitPrice,
            String currency,
            String countryCode,
            SlotStatus status,
            boolean isPaid,
            BigDecimal amount,
            ActivityType activityType
    ) {
        public SlotView(UUID id, String activityId, UUID placeId, Instant startsAt, Instant endsAt, int capacity,
                int reserved, int available, BigDecimal unitPrice, String currency, String countryCode,
                SlotStatus status, boolean isPaid, BigDecimal amount) {
            this(id, activityId, placeId, startsAt, endsAt, capacity, reserved, available, unitPrice, currency,
                    countryCode, status, isPaid, amount, ActivityType.ACTIVITY);
        }
        public SlotView(UUID id, String activityId, Instant startsAt, Instant endsAt, int capacity, int reserved, int available, BigDecimal unitPrice, String currency, String countryCode, SlotStatus status) {
            this(id, activityId, null, startsAt, endsAt, capacity, reserved, available, unitPrice, currency, countryCode, status, false, BigDecimal.ZERO, ActivityType.ACTIVITY);
        }
    }

    /**
     * La vue d'une reservation.
     *
     * <p>Les champs ajoutes en P5 sont la <strong>copie</strong> des conditions portee
     * par la reservation : {@code offerId} dit au mobile quelle route d'annulation
     * appeler ({@code /cancel-offer-booking} quand il est present, l'ancien
     * {@code /cancel} sinon), et {@code cancellationDeadline} lui permet d'annoncer
     * l'effet d'une annulation avant de la demander, sans recalculer un delai.</p>
     *
     * <p>Ils valent {@code null} ou zero pour les reservations d'avant P5 : le contrat
     * des ecrans existants ne change pas.</p>
     */
    public record BookingView(
            UUID id,
            String reference,
            String userId,
            String activityId,
            UUID slotId,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal totalAmount,
            String currency,
            String countryCode,
            BookingStatus status,
            PaymentStatus paymentStatus,
            String cancellationReason,
            Instant createdAt,
            Instant confirmedAt,
            Instant cancelledAt,
            Instant completedAt,
            ActivityType activityType,
            boolean automaticRefundAvailable,
            UUID offerId,
            OfferKind offerKind,
            Integer depositRate,
            CancellationWindow cancellationWindow,
            Integer lateToleranceMinutes,
            Instant slotStartsAt,
            Instant cancellationDeadline,
            BigDecimal amountRetained,
            Instant checkedInAt,
            /**
             * Combien de personnes sont DEJA entrees (F3.2).
             *
             * <p>Zero pour une reservation jamais scannee. C'est ce que l'ecran de
             * l'equipe affiche : « 3 personnes · 1 entree ».</p>
             */
            Integer checkedInCount,
            /**
             * Le NOM de l'offre (F3.1, preuve P6).
             *
             * <p>La carte affichait « Reference activite : 271be567-… » -- un
             * identifiant technique, parce que la vue ne portait que
             * {@code activityId}. Nul sur une reservation d'activite sans offre, et
             * sur les chemins unitaires qui n'ont pas besoin de la carte.</p>
             */
            String offerTitle,
            /**
             * Le LIEU, tel que l'offre le porte (F3.1).
             *
             * <p>{@code bookable_offers.location_name}, pose par
             * {@code attachPlace}. Aucun appel a place-service n'est fait : la
             * donnee est deja la, et la demander par reservation reintroduirait le
             * defaut de latence que F0.2 vient de corriger ailleurs.</p>
             */
            String offerLocationName,
            /** La COUVERTURE de l'offre : son media de position 0 (F3.1). */
            UUID offerCoverMediaId,
            /**
             * Ce qui reste a regler SUR PLACE (F3.1, preuve P6).
             *
             * <p><strong>Pourquoi un champ a part de {@code totalAmount}.</strong>
             * {@code totalAmount} est ce qui est du EN LIGNE, et il vaut ZERO quand
             * les paiements sont fermes -- {@code PaymentsPolicy.amountDue} le met a
             * zero. La carte affichait donc « Total : 0 XAF » pour une offre a
             * 2 500 FCFA par personne et trois participants. Ce champ-ci porte ce
             * que la personne devra vraiment payer a l'arrivee : prix unitaire ×
             * participants, calcule PAR LE SERVEUR.</p>
             *
             * <p>Zero pour une offre gratuite -- l'ecran affiche alors
             * « Gratuit » -- et nul quand la reservation n'a pas de prix unitaire
             * connu.</p>
             */
            BigDecimal amountDueOnSite
    ) {
        /** La forme d'avant P5, pour les appelants qui ne portent pas d'offre. */
        public BookingView(UUID id, String reference, String userId, String activityId, UUID slotId, int quantity,
                BigDecimal unitPrice, BigDecimal totalAmount, String currency, String countryCode,
                BookingStatus status, PaymentStatus paymentStatus, String cancellationReason, Instant createdAt,
                Instant confirmedAt, Instant cancelledAt, Instant completedAt, ActivityType activityType,
                boolean automaticRefundAvailable) {
            this(id, reference, userId, activityId, slotId, quantity, unitPrice, totalAmount, currency, countryCode,
                    status, paymentStatus, cancellationReason, createdAt, confirmedAt, cancelledAt, completedAt,
                    activityType, automaticRefundAvailable, null, null, null, null, null, null, null,
                    BigDecimal.ZERO, null, null, null, null, null, null);
        }
    }

    public record HistoryView(
            UUID id,
            String action,
            String details,
            Instant occurredAt
    ) {}
}
