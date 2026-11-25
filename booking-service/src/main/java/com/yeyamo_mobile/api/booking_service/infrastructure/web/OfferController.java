package com.yeyamo_mobile.api.booking_service.infrastructure.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.booking_service.application.OfferDtos.ChangeSlotCapacity;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.CreateOffer;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.CreateOfferSlot;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.CreateRecurrence;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.OfferDetailView;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.OfferSlotView;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.OfferSummaryView;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.RecurrenceResult;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.UpdateOffer;
import com.yeyamo_mobile.api.booking_service.application.OfferService;
import com.yeyamo_mobile.api.booking_service.application.OfferSlotService;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;

/**
 * Les routes du partenaire pour ses offres réservables.
 *
 * <p>Préfixe {@code /api/v1/booking-management/offers}, sous le même garde-fou que les
 * créneaux existants : {@code /api/v1/booking-management/**} exige le rôle
 * {@code ADMIN} ou {@code PARTNER} ({@code SecurityConfig}). Les routes de créneaux
 * déjà en place ({@code /slots}, {@code /experience-slots}, {@code /slots/{id}/close})
 * ne sont pas touchées : elles servent les créneaux libres et les expériences.</p>
 */
@RestController
@RequestMapping("/api/v1/booking-management/offers")
@SecurityRequirement(name = "bearerAuth")
public class OfferController {

    private final OfferService offers;
    private final OfferSlotService slots;

    public OfferController(OfferService offers, OfferSlotService slots) {
        this.offers = offers;
        this.slots = slots;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OfferDetailView create(
            Authentication authentication,
            @Valid @RequestBody CreateOffer body,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        return offers.create(body, authentication.getName(), correlation);
    }

    /** `scope` vaut `active`, `draft` ou `past`. */
    @GetMapping("/me")
    public List<OfferSummaryView> mine(
            Authentication authentication,
            @RequestParam(defaultValue = "active") String scope) {
        return offers.mine(authentication.getName(), scope);
    }

    @GetMapping("/{id}")
    public OfferDetailView detail(Authentication authentication, @PathVariable UUID id) {
        return offers.detail(id, authentication.getName());
    }

    @PutMapping("/{id}")
    public OfferDetailView update(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateOffer body,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        return offers.update(id, body, authentication.getName(), correlation);
    }

    @PostMapping("/{id}/publish")
    public OfferDetailView publish(
            Authentication authentication,
            @PathVariable UUID id,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        return offers.publish(id, authentication.getName(), correlation);
    }

    @PostMapping("/{id}/unpublish")
    public OfferDetailView unpublish(
            Authentication authentication,
            @PathVariable UUID id,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        return offers.unpublish(id, authentication.getName(), correlation);
    }

    // ------------------------------------------------------------- créneaux

    @PostMapping("/{id}/slots")
    @ResponseStatus(HttpStatus.CREATED)
    public OfferSlotView createSlot(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody CreateOfferSlot body,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        return slots.createOne(id, body, authentication.getName(), correlation);
    }

    @PostMapping("/{id}/slots/recurrence")
    @ResponseStatus(HttpStatus.CREATED)
    public RecurrenceResult createRecurrence(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody CreateRecurrence body,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        return slots.createRecurrence(id, body, authentication.getName(), correlation);
    }

    @GetMapping("/{id}/slots")
    public List<OfferSlotView> listSlots(
            Authentication authentication,
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant until) {
        return slots.list(id, authentication.getName(), from, until);
    }

    @PostMapping("/{id}/slots/{slotId}/close")
    public OfferSlotView closeSlot(
            Authentication authentication,
            @PathVariable UUID id,
            @PathVariable UUID slotId,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        return slots.close(id, slotId, authentication.getName(), correlation);
    }

    @PostMapping("/{id}/slots/{slotId}/reopen")
    public OfferSlotView reopenSlot(
            Authentication authentication,
            @PathVariable UUID id,
            @PathVariable UUID slotId,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        return slots.reopen(id, slotId, authentication.getName(), correlation);
    }

    @PatchMapping("/{id}/slots/{slotId}/capacity")
    public OfferSlotView changeCapacity(
            Authentication authentication,
            @PathVariable UUID id,
            @PathVariable UUID slotId,
            @Valid @RequestBody ChangeSlotCapacity body) {
        return slots.changeCapacity(id, slotId, body.capacity(), authentication.getName());
    }

    @DeleteMapping("/{id}/slots/{slotId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSlot(
            Authentication authentication,
            @PathVariable UUID id,
            @PathVariable UUID slotId,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlation) {
        slots.delete(id, slotId, authentication.getName(), correlation);
    }
}
