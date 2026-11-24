package com.yeyamo_mobile.api.event_service.dto;

import java.time.Instant;
import java.util.UUID;

import com.yeyamo_mobile.api.event_service.enums.EventStatus;

/**
 * Une ligne de « Mes evenements ».
 *
 * <p>{@code presentedStatus} vaut {@code COMPLETED} pour un evenement publie dont la
 * fin est passee : l'etat est <strong>deduit a la lecture</strong>, aucun ordonnanceur
 * ne le pose en base. {@code soldCount} vaut {@code null} quand la billetterie n'a pas
 * repondu : une lecture ne doit pas echouer pour cela.</p>
 */
public record PartnerEventSummaryResponse(UUID id, String title, EventStatus status, EventStatus presentedStatus,
        Instant startAt, Instant endAt, UUID placeId, String locationName, UUID coverMediaId,
        Integer capacity, Long soldCount) {
}
