package com.yeyamo_mobile.api.admin_service.event;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.admin_service.service.ValidationService;

/**
 * Un lieu proposé par un partenaire depuis son événement doit entrer dans la file de
 * validation de la console — et n'y entrer qu'une fois, même si Kafka rejoue.
 */
class PlaceValidationRequestedConsumerTests {

    private static final UUID PLACE = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final UUID PARTNER = UUID.fromString("66666666-6666-4666-8666-666666666666");

    private final ValidationService service = mock(ValidationService.class);
    private final AdminProcessedEventRepository processed = mock(AdminProcessedEventRepository.class);

    @Test
    @DisplayName("La proposition entre dans la file de validation, avec son partenaire")
    void proposalEntersTheQueue() throws Exception {
        when(processed.existsById(any())).thenReturn(false);

        consumer().consume(requested());

        verify(service).createPlaceValidationFromEvent(PLACE, PARTNER, "Bar des Sports");
        verify(processed).save(any(AdminProcessedEvent.class));
    }

    @Test
    @DisplayName("Un rejeu ne crée pas un second dossier")
    void replayCreatesNothing() throws Exception {
        when(processed.existsById(any())).thenReturn(true);

        consumer().consume(requested());

        verify(service, never()).createPlaceValidationFromEvent(any(), any(), any());
        verify(processed, never()).save(any());
    }

    @Test
    @DisplayName("Un autre événement de place-service est ignoré")
    void otherPlaceEventsAreIgnored() throws Exception {
        consumer().consume("""
                {"eventId":"77777777-7777-4777-8777-777777777777","eventType":"place.created",
                 "payload":{"placeId":"%s"}}""".formatted(PLACE));

        verify(service, never()).createPlaceValidationFromEvent(any(), any(), any());
    }

    @Test
    @DisplayName("Une proposition sans partenaire connu est acceptée quand même")
    void proposalWithoutPartnerIsStillQueued() throws Exception {
        when(processed.existsById(any())).thenReturn(false);

        consumer().consume("""
                {"eventId":"88888888-8888-4888-8888-888888888888","eventType":"place.validation_requested",
                 "payload":{"placeId":"%s","name":"Bar des Sports"}}""".formatted(PLACE));

        verify(service).createPlaceValidationFromEvent(PLACE, null, "Bar des Sports");
    }

    private PlaceValidationRequestedConsumer consumer() {
        return new PlaceValidationRequestedConsumer(new ObjectMapper(), service, processed);
    }

    private static String requested() {
        return """
                {"eventId":"99999999-9999-4999-8999-999999999999","eventType":"place.validation_requested",
                 "eventVersion":1,"producer":"place-service",
                 "payload":{"placeId":"%s","proposedByPartnerId":"%s","name":"Bar des Sports",
                            "city":"Douala","eventIds":["11111111-1111-4111-8111-111111111111"]}}"""
                .formatted(PLACE, PARTNER);
    }
}
