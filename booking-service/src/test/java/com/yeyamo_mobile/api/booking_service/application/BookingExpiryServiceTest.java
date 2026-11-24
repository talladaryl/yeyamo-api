package com.yeyamo_mobile.api.booking_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Limit;

import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingRepository;

/**
 * Les reservations impayees rendent leur capacite de creneau.
 *
 * <p>Sans ce balayage, {@code activity_slots.reserved_count} restait incremente
 * jusqu'a la date de l'activite : le creneau s'affichait complet sans avoir
 * rien vendu. booking-service n'avait aucun ordonnanceur d'expiration.</p>
 */
class BookingExpiryServiceTest {

    private BookingRepository bookings;
    private BookingApplicationService service;
    private BookingExpiryService expiry;

    @BeforeEach
    void setup() {
        bookings = mock(BookingRepository.class);
        service = mock(BookingApplicationService.class);
        expiry = new BookingExpiryService(bookings, service, 15);
    }

    @Test
    void aStaleBookingIsCancelledThroughTheExistingPath() {
        UUID bookingId = UUID.randomUUID();

        assertTrue(expiry.expire(bookingId));

        // Le chemin d'annulation existant : il prend le verrou pessimiste sur
        // le creneau, rend la capacite, annule la saga et publie la commande
        // d'annulation d'autorisation. Rien n'est reimplemente.
        verify(service).cancel(eq("system-expiry"), eq(bookingId), anyString(),
                eq("booking:" + bookingId + ":expiry"), any(), eq(true));
    }

    @Test
    void theIdempotencyKeyIsDerivedFromTheBookingSoAReplayIsHarmless() {
        UUID bookingId = UUID.randomUUID();

        expiry.expire(bookingId);
        expiry.expire(bookingId);

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(service, org.mockito.Mockito.times(2))
                .cancel(anyString(), eq(bookingId), anyString(), key.capture(), any(), anyBoolean());
        // La meme cle les deux fois : `cancel` retrouve son recu de commande et
        // ne rend pas la capacite une seconde fois.
        assertEquals(key.getAllValues().get(0), key.getAllValues().get(1));
    }

    @Test
    void theSweepAsksForPendingPaymentsOlderThanTheGrace() {
        when(bookings.findStalePendingPaymentIds(any(Instant.class), any(Limit.class)))
                .thenReturn(List.of());

        expiry.releaseStaleBookings();

        ArgumentCaptor<Instant> threshold = ArgumentCaptor.forClass(Instant.class);
        verify(bookings).findStalePendingPaymentIds(threshold.capture(), any(Limit.class));
        // Quinze minutes : l'operateur Mobile Money abandonne de lui-meme au
        // bout de dix, il faut laisser le temps de saisir le code secret.
        long minutesAgo = java.time.Duration.between(threshold.getValue(), Instant.now()).toMinutes();
        assertTrue(minutesAgo >= 14 && minutesAgo <= 16, "seuil a " + minutesAgo + " minutes");
    }

    @Test
    void anEmptySweepCancelsNothing() {
        when(bookings.findStalePendingPaymentIds(any(Instant.class), any(Limit.class)))
                .thenReturn(List.of());

        expiry.releaseStaleBookings();

        verify(service, never()).cancel(anyString(), any(UUID.class), anyString(), anyString(),
                any(), anyBoolean());
    }

    @Test
    void oneFailingBookingDoesNotStopTheOthers() {
        UUID broken = UUID.randomUUID();
        UUID healthy = UUID.randomUUID();
        when(bookings.findStalePendingPaymentIds(any(Instant.class), any(Limit.class)))
                .thenReturn(List.of(broken, healthy));
        org.mockito.Mockito.doThrow(new IllegalStateException("verrou indisponible"))
                .when(service).cancel(anyString(), eq(broken), anyString(), anyString(), any(), anyBoolean());

        expiry.releaseStaleBookings();

        // La capacite de l'autre doit quand meme revenir.
        verify(service).cancel(anyString(), eq(healthy), anyString(), anyString(), any(), anyBoolean());
    }

    @Test
    void theGraceIsConfigurable() {
        BookingExpiryService longer = new BookingExpiryService(bookings, service, 45);
        when(bookings.findStalePendingPaymentIds(any(Instant.class), any(Limit.class)))
                .thenReturn(List.of());

        longer.releaseStaleBookings();

        ArgumentCaptor<Instant> threshold = ArgumentCaptor.forClass(Instant.class);
        verify(bookings).findStalePendingPaymentIds(threshold.capture(), any(Limit.class));
        long minutesAgo = java.time.Duration.between(threshold.getValue(), Instant.now()).toMinutes();
        assertTrue(minutesAgo >= 44 && minutesAgo <= 46, "seuil a " + minutesAgo + " minutes");
    }
}
