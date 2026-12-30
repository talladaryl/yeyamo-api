package com.yeyamo_mobile.api.event_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.event_service.dto.EventRequest;
import com.yeyamo_mobile.api.event_service.dto.EventResponse;
import com.yeyamo_mobile.api.event_service.dto.EventUpdateRequest;
import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.OrganizerType;
import com.yeyamo_mobile.api.event_service.event.EventPublisher;
import com.yeyamo_mobile.api.event_service.exception.ApiException;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.outbox.EventOutboxRepository;
import com.yeyamo_mobile.api.event_service.partner.PartnerStatusGuard;
import com.yeyamo_mobile.api.event_service.partner.PlaceSummaryClient;
import com.yeyamo_mobile.api.event_service.partner.TicketSummaryClient;
import com.yeyamo_mobile.api.event_service.repository.EventMediaRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRegistrationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;

/**
 * L'adresse choisie dans la recherche du serveur : la sortie garde la reference du lieu
 * retenu, et la perd des qu'un lieu de YeYamo prend le relais.
 */
class EventLocationSearchTests {

    private static final UUID PARTNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID PLACE = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final Instant SOON = Instant.now().plusSeconds(86_400);
    private static final String CHOSEN = "ChIJ0abcDEF_123-456";

    private final EventRepository events = mock(EventRepository.class);
    private final EventOutboxRepository outbox = mock(EventOutboxRepository.class);
    private final PartnerStatusGuard partnerStatus = mock(PartnerStatusGuard.class);
    private final PlaceSummaryClient places = mock(PlaceSummaryClient.class);
    private final TicketSummaryClient summaries = mock(TicketSummaryClient.class);
    private final ObjectMapper mapper = com.fasterxml.jackson.databind.json.JsonMapper.builder()
            .addModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
            .build();
    private EventService service;

    @BeforeEach
    void setUp() {
        service = new EventService(events, mock(EventRegistrationRepository.class),
                new EventPublisher(mapper, outbox), null, null, null, null, partnerStatus,
                summaries, mock(EventMediaRepository.class), null, places);
        when(events.save(any(Event.class))).thenAnswer(invocation -> {
            Event saved = invocation.getArgument(0);
            if (saved.getId() == null) saved.setId(UUID.randomUUID());
            return saved;
        });
        when(partnerStatus.approvedPartnerId("owner-1")).thenReturn(PARTNER);
    }

    @Test
    @DisplayName("Une sortie creee sur une adresse cherchee garde la reference du lieu")
    void aSearchedAddressKeepsItsReference() {
        EventRequest request = explorerRequest();
        request.setLocationPlaceId(CHOSEN);

        service.create(request, null, "explorer-1");

        Event saved = captureSaved();
        assertEquals(CHOSEN, saved.getLocationPlaceId());
        assertEquals("Place du Gouvernement", saved.getLocationName());
        assertEquals(4.05, saved.getLocationLatitude());
        assertEquals(CHOSEN, EventResponse.from(saved).locationPlaceId());
    }

    @Test
    @DisplayName("Sans recherche d'adresse, le comportement actuel ne change pas")
    void anOutingWithoutTheSearchIsUnchanged() {
        service.create(explorerRequest(), null, "explorer-1");

        Event saved = captureSaved();
        assertNull(saved.getLocationPlaceId());
        assertEquals("Douala", saved.getLocationAddress());
    }

    @Test
    @DisplayName("Un lieu de YeYamo efface la reference de la recherche")
    void aPublishedPlaceClearsTheReference() {
        when(places.requireUsable(eq(PLACE), any())).thenReturn(new PlaceSummaryClient.PlaceSummary(PLACE,
                "Hotel du Centre", "Bonanjo, Douala", "Douala", "CM", 4.0469, 9.6966, "PUBLISHED", null));
        EventRequest request = explorerRequest();
        request.setOrganizerType(OrganizerType.PARTNER);
        request.setCapacity(100);
        request.setPlaceId(PLACE);
        request.setLocationPlaceId(CHOSEN);

        service.create(request, null, "owner-1");

        Event saved = captureSaved();
        assertEquals("Bonanjo, Douala", saved.getLocationAddress());
        assertNull(saved.getLocationPlaceId(), "l'adresse ne vient plus de la recherche");
    }

    @Test
    @DisplayName("Un lieu de YeYamo et une adresse cherchee ensemble sont refuses")
    void aPlaceAndASearchedAddressTogetherAreRefused() {
        EventRequest request = explorerRequest();
        request.setCapacity(30);
        request.setPlaceId(PLACE);
        request.setLocationName(null);
        request.setLocationAddress(null);
        request.setLocationLatitude(null);
        request.setLocationLongitude(null);
        request.setLocationPlaceId(CHOSEN);

        ApiException refused = assertThrows(ApiException.class, () -> service.create(request, null, "explorer-1"));
        assertEquals("EVENT_LOCATION_AMBIGUOUS", refused.getCode());
    }

    @Test
    @DisplayName("Changer d'adresse met la reference a jour, l'absence de reference ne l'efface pas")
    void updatingTheAddressUpdatesTheReference() {
        Event event = storedOuting();
        when(events.findById(event.getId())).thenReturn(Optional.of(event));
        when(summaries.require(event.getId()))
                .thenReturn(new TicketSummaryClient.Summary("event", 1, 0L, java.util.List.of(), 100));

        EventUpdateRequest request = updateRequest();
        request.setLocationName("Boulevard de la Liberte");
        request.setLocationAddress("Akwa, Douala");
        request.setLocationLatitude(4.06);
        request.setLocationLongitude(9.71);
        request.setLocationPlaceId("ChIJ-nouvelle-adresse");
        service.update(event.getId(), request, null, "owner-1");
        assertEquals("ChIJ-nouvelle-adresse", event.getLocationPlaceId());

        service.update(event.getId(), updateRequest(), null, "owner-1");
        assertEquals("ChIJ-nouvelle-adresse", event.getLocationPlaceId(),
                "une requete qui ne parle pas d'adresse ne touche pas la reference");
    }

    private Event captureSaved() {
        ArgumentCaptor<Event> captor = ArgumentCaptor.forClass(Event.class);
        org.mockito.Mockito.verify(events, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        return captor.getValue();
    }

    private EventRequest explorerRequest() {
        EventRequest request = new EventRequest();
        request.setTitle("Concert au bord du fleuve");
        request.setDescription("Une soiree de musique live.");
        request.setStartAt(SOON);
        request.setEndAt(SOON.plusSeconds(10_800));
        request.setCapacity(30);
        request.setLocationName("Place du Gouvernement");
        request.setLocationAddress("Douala");
        request.setLocationLatitude(4.05);
        request.setLocationLongitude(9.70);
        return request;
    }

    private EventUpdateRequest updateRequest() {
        EventUpdateRequest request = new EventUpdateRequest();
        request.setTitle("Concert au bord du fleuve");
        request.setDescription("Programme mis a jour.");
        request.setStartAt(SOON);
        request.setEndAt(SOON.plusSeconds(10_800));
        return request;
    }

    private Event storedOuting() {
        Event event = new Event();
        event.setId(UUID.randomUUID());
        event.setTitle("Concert au bord du fleuve");
        event.setOwnerUserId("owner-1");
        // Seul un evenement de partenaire change de lieu apres creation : c'est le
        // comportement actuel, que ce lot ne touche pas.
        event.setOrganizerType(OrganizerType.PARTNER);
        event.setPartnerId(PARTNER);
        event.setStatus(EventStatus.PUBLISHED);
        event.setStartAt(SOON);
        event.setEndAt(SOON.plusSeconds(10_800));
        event.setCapacity(30);
        event.setRegisteredCount(0);
        event.setLocationName("Place du Gouvernement");
        event.setLocationAddress("Douala");
        event.setLocationLatitude(4.05);
        event.setLocationLongitude(9.70);
        event.setLocationPlaceId(CHOSEN);
        return event;
    }
}
