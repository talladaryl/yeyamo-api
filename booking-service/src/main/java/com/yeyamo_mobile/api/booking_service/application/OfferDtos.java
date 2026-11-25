package com.yeyamo_mobile.api.booking_service.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.yeyamo_mobile.api.booking_service.domain.CancellationWindow;
import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.domain.OfferStatus;
import com.yeyamo_mobile.api.booking_service.domain.ProposedPlaceStatus;
import com.yeyamo_mobile.api.booking_service.domain.SlotStatus;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** Les corps et les vues des offres réservables et de leurs créneaux. */
public final class OfferDtos {

    private OfferDtos() {}

    /**
     * Un lieu que le partenaire signale lui-même.
     *
     * <p>Mêmes contraintes que {@code ProposedPlaceRequest} d'event-service, pour que
     * l'application n'ait qu'une règle à connaître.</p>
     */
    public record ProposedPlace(
            @NotBlank @Size(max = 255) String name,
            @NotBlank @Size(max = 500) String address,
            @Size(max = 160) String city,
            @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
            @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
            String categoryId) {}

    /**
     * Création d'une offre. {@code partnerId} et {@code ownerUserId} ne s'y trouvent
     * pas : le serveur les pose depuis la projection de statut du partenaire.
     */
    public record CreateOffer(
            @NotNull OfferKind kind,
            @NotBlank @Size(max = 160) String title,
            @Size(max = 5000) String description,
            @Size(max = 5) List<UUID> mediaIds,
            UUID placeId,
            @Valid ProposedPlace proposedPlace,
            @NotNull @PositiveOrZero BigDecimal unitPrice,
            @Min(10) @Max(50) Integer depositRate,
            CancellationWindow cancellationWindow,
            Integer lateToleranceMinutes,
            @Min(1) @Max(20) Integer maxPartySize,
            @Pattern(regexp = "[A-Z]{2}") String countryCode) {}

    /**
     * Modification. Les champs absents ne sont pas touchés ; ceux qui sont verrouillés
     * après la première réservation confirmée sont refusés s'ils changent.
     */
    public record UpdateOffer(
            @NotBlank @Size(max = 160) String title,
            @Size(max = 5000) String description,
            @Size(max = 5) List<UUID> mediaIds,
            UUID placeId,
            @Valid ProposedPlace proposedPlace,
            @PositiveOrZero BigDecimal unitPrice,
            @Min(10) @Max(50) Integer depositRate,
            CancellationWindow cancellationWindow,
            Integer lateToleranceMinutes,
            @Min(1) @Max(20) Integer maxPartySize) {}

    /** Un créneau unique. */
    public record CreateOfferSlot(
            @NotNull Instant startsAt,
            @NotNull Instant endsAt,
            @Min(1) int capacity) {}

    /**
     * Une répétition hebdomadaire.
     *
     * <p>Les heures sont lues à l'heure de Douala : « 10:00 » veut dire dix heures sur
     * place, quel que soit le fuseau du téléphone qui envoie la demande.</p>
     */
    public record CreateRecurrence(
            @NotEmpty List<@Pattern(regexp = "MON|TUE|WED|THU|FRI|SAT|SUN") String> weekdays,
            @NotEmpty List<@Pattern(regexp = "([01]\\d|2[0-3]):[0-5]\\d") String> startTimes,
            @Min(15) @Max(1440) int durationMinutes,
            @NotNull LocalDate fromDate,
            @NotNull LocalDate untilDate,
            @Min(1) int capacity) {}

    public record ChangeSlotCapacity(@Min(1) int capacity) {}

    /** Le résultat d'une répétition : ce qui a été créé, et ce qui existait déjà. */
    public record RecurrenceResult(int created, int skipped, List<OfferSlotView> slots) {}

    public record OfferSlotView(
            UUID id,
            UUID offerId,
            Instant startsAt,
            Instant endsAt,
            int capacity,
            int reserved,
            int available,
            SlotStatus status,
            boolean open) {}

    /** Une ligne de la liste « Mes activités et tables ». */
    public record OfferSummaryView(
            UUID id,
            OfferKind kind,
            String title,
            OfferStatus status,
            UUID coverMediaId,
            String locationName,
            BigDecimal unitPrice,
            String currency,
            Instant nextSlotStartsAt,
            Long upcomingBookings) {}

    public record OfferDetailView(
            UUID id,
            OfferKind kind,
            String title,
            String description,
            OfferStatus status,
            UUID coverMediaId,
            List<UUID> mediaIds,
            UUID placeId,
            String locationName,
            String locationAddress,
            Double locationLatitude,
            Double locationLongitude,
            ProposedPlaceStatus proposedPlaceStatus,
            BigDecimal unitPrice,
            String currency,
            Integer depositRate,
            CancellationWindow cancellationWindow,
            Integer lateToleranceMinutes,
            int maxPartySize,
            boolean hasConfirmedBookings,
            Instant nextSlotStartsAt,
            Long upcomingBookings,
            String countryCode) {}

    /** La vue publique : les conditions, et les créneaux réservables. */
    public record PublicOfferView(
            UUID id,
            OfferKind kind,
            String title,
            String description,
            UUID partnerId,
            UUID coverMediaId,
            List<UUID> mediaIds,
            UUID placeId,
            String locationName,
            String locationAddress,
            Double locationLatitude,
            Double locationLongitude,
            boolean placePendingVerification,
            BigDecimal unitPrice,
            String currency,
            Integer depositRate,
            CancellationWindow cancellationWindow,
            Integer lateToleranceMinutes,
            int maxPartySize,
            List<OfferSlotView> slots) {}
}
