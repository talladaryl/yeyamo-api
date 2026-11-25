package com.yeyamo_mobile.api.booking_service.infrastructure.web;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.booking_service.application.OfferBookingService;
import com.yeyamo_mobile.api.booking_service.application.OfferBookingService.CancellationOutcome;
import com.yeyamo_mobile.api.booking_service.application.OfferBookingService.CheckInResult;
import com.yeyamo_mobile.api.booking_service.application.OfferBookingService.ParticipantView;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Les routes de P5 autour d'une réservation : QR, contrôle à l'entrée, annulation
 * selon le délai, participants d'un créneau et présence.
 *
 * <p>{@code POST /api/v1/bookings/{id}/cancel} existe déjà et garde son contrat pour
 * les créneaux libres et les expériences. L'annulation d'une réservation d'offre, elle,
 * suit les règles de P5 : c'est {@code /cancel-offer-booking} qui les applique, et le
 * mobile l'appelle pour ces réservations. Les deux chemins restent donc explicites, et
 * l'ancien n'a pas changé de comportement sous les pieds de ses appelants.</p>
 */
@RestController
@SecurityRequirement(name = "bearerAuth")
public class OfferBookingController {

    private final OfferBookingService service;

    public OfferBookingController(OfferBookingService service) {
        this.service = service;
    }

    /** Le contenu à encoder dans le QR, pour le propriétaire de la réservation. */
    @GetMapping("/api/v1/bookings/{id}/qr")
    public QrResponse qr(Authentication authentication, @PathVariable UUID id) {
        return new QrResponse(id, service.qrToken(id, authentication.getName()));
    }

    /** Contrôle à l'entrée, par le partenaire propriétaire de l'offre. */
    @PostMapping("/api/v1/bookings/check-in")
    public CheckInResult checkIn(
            Authentication authentication,
            @Valid @RequestBody CheckInRequest body,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        return service.checkIn(body.token(), body.slotId(), authentication.getName(), correlation);
    }

    /** Annulation d'une réservation d'offre, selon la copie de ses conditions. */
    @PostMapping("/api/v1/bookings/{id}/cancel-offer-booking")
    public CancellationOutcome cancel(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody CancelRequest body,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        return service.cancel(id, authentication.getName(), body.reason(), correlation);
    }

    /**
     * Les participants d'un créneau, pour le partenaire.
     *
     * <p>L'en-tête d'autorisation est transmis au résolveur d'identités : les noms
     * affichés sont lus chez user-service avec le jeton de l'appelant, sans route
     * interne et sans élargir ses droits.</p>
     */
    @GetMapping("/api/v1/booking-management/slots/{slotId}/participants")
    public List<ParticipantView> participants(
            Authentication authentication,
            @PathVariable UUID slotId,
            @RequestHeader(value = org.springframework.http.HttpHeaders.AUTHORIZATION, required = false)
            String authorization) {
        return service.participants(slotId, authentication.getName(), authorization);
    }

    /** « Présent » ou « Absent », marqué à la main par le partenaire. */
    @PostMapping("/api/v1/bookings/{id}/attendance")
    public ParticipantView attendance(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody AttendanceRequest body,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        return service.markAttendance(id, body.status(), authentication.getName(), correlation);
    }

    public record QrResponse(UUID bookingId, String token) {}

    public record CheckInRequest(@NotBlank String token, UUID slotId) {}

    public record CancelRequest(@Size(max = 500) String reason) {}

    public record AttendanceRequest(@Pattern(regexp = "PRESENT|NO_SHOW") @NotBlank String status) {}
}
