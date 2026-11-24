package com.yeyamo_mobile.api.event_service.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.OrganizerType;
import com.yeyamo_mobile.api.event_service.enums.ProposedPlaceStatus;
import com.yeyamo_mobile.api.event_service.event.EventPublisher;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.models.EventMedia;
import com.yeyamo_mobile.shared.geography.GeographicFields;
import com.yeyamo_mobile.api.event_service.repository.EventMediaRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRegistrationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;
import com.yeyamo_mobile.api.event_service.service.EventService;

/**
 * Ce que l'écran du partenaire a besoin de lire dans le détail d'un événement.
 *
 * <p>Sans {@code proposedPlaceStatus}, l'application ne peut pas afficher « Lieu en
 * cours de vérification » ; sans {@code mediaIds}, l'écran de modification perdrait
 * la galerie et son ordre.</p>
 */
class PartnerEventDetailResponseTests {

    private static final UUID PARTNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID FIRST = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID SECOND = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private final EventRepository events = mock(EventRepository.class);
    private final EventMediaRepository media = mock(EventMediaRepository.class);

    private EventService service() {
        return new EventService(events, mock(EventRegistrationRepository.class), mock(EventPublisher.class),
                null, null, null, null, null, null, media, null, null);
    }

    @Test
    @DisplayName("Le détail porte le lieu proposé en attente, la galerie dans l'ordre et le partenaire")
    void detailCarriesWhatThePartnerScreenNeeds() {
        Event event = partnerEvent();
        event.setProposedPlaceStatus(ProposedPlaceStatus.PENDING);
        when(events.findById(event.getId())).thenReturn(Optional.of(event));
        when(media.findByEventIdOrderByPositionAsc(event.getId()))
                .thenReturn(List.of(new EventMedia(event.getId(), FIRST, 0), new EventMedia(event.getId(), SECOND, 1)));

        EventResponse response = service().getById(event.getId(), "owner-1", false);

        assertEquals(ProposedPlaceStatus.PENDING, response.proposedPlaceStatus());
        // Position 0 = couverture : l'ordre est celui de la galerie, pas celui de la base.
        assertEquals(List.of(FIRST, SECOND), response.mediaIds());
        assertEquals(OrganizerType.PARTNER, response.organizerType());
        assertEquals(PARTNER, response.partnerId());
        assertEquals("CM", response.countryCode());
        assertEquals("Bar des Sports", response.locationName());
        assertEquals(4.05, response.locationLatitude());
    }

    @Test
    @DisplayName("Un événement rattaché à un lieu publié n'a plus de statut de proposition")
    void attachedPlaceHasNoProposalStatus() {
        Event event = partnerEvent();
        event.setPlaceId(UUID.randomUUID());
        when(events.findById(event.getId())).thenReturn(Optional.of(event));
        when(media.findByEventIdOrderByPositionAsc(any())).thenReturn(List.of());

        EventResponse response = service().getById(event.getId(), "owner-1", false);

        assertNull(response.proposedPlaceStatus());
        assertTrue(response.mediaIds().isEmpty());
    }

    @Test
    @DisplayName("Une sortie d'explorateur garde exactement la même réponse qu'avant")
    void explorerOutingKeepsItsResponse() {
        Event event = partnerEvent();
        event.setOrganizerType(OrganizerType.EXPLORER);
        event.setPartnerId(null);
        event.setProposedPlaceStatus(null);

        EventResponse response = EventResponse.from(event);

        assertEquals(OrganizerType.EXPLORER, response.organizerType());
        assertNull(response.partnerId());
        assertNull(response.proposedPlaceStatus());
        // La fabrique sans galerie rend une liste vide, jamais null : le client
        // mobile peut la parcourir sans garde.
        assertTrue(response.mediaIds().isEmpty());
    }

    private static Event partnerEvent() {
        Event event = new Event();
        event.setId(UUID.randomUUID());
        event.setTitle("Concert au bord du fleuve");
        event.setDescription("Une soiree de musique live.");
        event.setOwnerUserId("owner-1");
        event.setPartnerId(PARTNER);
        event.setOrganizerType(OrganizerType.PARTNER);
        event.setStatus(EventStatus.PUBLISHED);
        event.setStartAt(Instant.now().plusSeconds(86_400));
        event.setEndAt(Instant.now().plusSeconds(97_200));
        event.setCapacity(100);
        event.setRegisteredCount(0);
        event.setLocationName("Bar des Sports");
        event.setLocationAddress("Akwa, Douala");
        event.setLocationLatitude(4.05);
        event.setLocationLongitude(9.70);
        event.setGeography(new GeographicFields("CM"));
        return event;
    }
}
