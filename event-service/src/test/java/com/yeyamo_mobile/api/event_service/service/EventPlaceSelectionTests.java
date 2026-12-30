package com.yeyamo_mobile.api.event_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.event_service.dto.EventRequest;
import com.yeyamo_mobile.api.event_service.dto.EventUpdateRequest;
import com.yeyamo_mobile.api.event_service.dto.ProposedPlaceRequest;
import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.OrganizerType;
import com.yeyamo_mobile.api.event_service.enums.ProposedPlaceStatus;
import com.yeyamo_mobile.api.event_service.event.EventPublisher;
import com.yeyamo_mobile.api.event_service.exception.ApiException;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.outbox.EventOutboxMessage;
import com.yeyamo_mobile.api.event_service.outbox.EventOutboxRepository;
import com.yeyamo_mobile.api.event_service.partner.PartnerStatusGuard;
import com.yeyamo_mobile.api.event_service.partner.PlaceSummaryClient;
import com.yeyamo_mobile.api.event_service.partner.TicketSummaryClient;
import com.yeyamo_mobile.api.event_service.repository.EventMediaRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRegistrationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;

/**
 * Le lieu d'un événement de partenaire : soit un lieu de YeYamo déjà publié, soit un
 * lieu que le partenaire signale lui-même. Un seul des deux, jamais aucun — et une
 * fois le premier billet vendu, plus de changement.
 */
class EventPlaceSelectionTests {

    private static final UUID PARTNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID PLACE = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final Instant SOON = Instant.now().plusSeconds(86_400);

    private final EventRepository events = mock(EventRepository.class);
    private final EventOutboxRepository outbox = mock(EventOutboxRepository.class);
    private final PartnerStatusGuard partnerStatus = mock(PartnerStatusGuard.class);
    private final TicketSummaryClient summaries = mock(TicketSummaryClient.class);
    private final PlaceSummaryClient places = mock(PlaceSummaryClient.class);

    // Le meme reglage que le contexte Spring : l'enveloppe porte des instants ISO.
    private final ObjectMapper mapper = com.fasterxml.jackson.databind.json.JsonMapper.builder()
            .addModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
            .build();
    private EventService service;

    @BeforeEach
    void setUp() {
        // Un vrai EventPublisher sur une outbox simulee : le test verifie donc ce qui
        // est reellement ecrit dans l'outbox, pas un appel de methode.
        EventPublisher publisher = new EventPublisher(mapper, outbox);
        service = new EventService(events, mock(EventRegistrationRepository.class), publisher, null, null, null,
                null, partnerStatus, summaries, mock(EventMediaRepository.class), null, places);
        when(events.save(any(Event.class))).thenAnswer(invocation -> {
            Event saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(UUID.randomUUID());
            }
            return saved;
        });
        when(partnerStatus.approvedPartnerId("owner-1")).thenReturn(PARTNER);
    }

    // ------------------------------------------------------- lieu existant

    @Test
    @DisplayName("Un lieu publié est accepté, et ses champs sont recopiés sur l'événement")
    void publishedPlaceIsAcceptedAndCopied() {
        when(places.requireUsable(eq(PLACE), any())).thenReturn(summary("PUBLISHED"));

        EventRequest request = partnerRequest();
        request.setPlaceId(PLACE);
        // Le client a envoye autre chose : c'est le lieu qui fait foi.
        request.setLocationName("Nom envoye par le telephone");
        request.setLocationAddress("Adresse envoyee par le telephone");

        service.create(request, null, "owner-1");

        Event saved = captureSaved();
        assertEquals(PLACE, saved.getPlaceId());
        assertEquals("Hotel du Centre", saved.getLocationName());
        assertEquals("Bonanjo, Douala", saved.getLocationAddress());
        assertEquals(4.0469, saved.getLocationLatitude());
        assertEquals(9.6966, saved.getLocationLongitude());
        // Rien a valider : le lieu est deja au catalogue.
        assertNull(saved.getProposedPlaceStatus());
        assertTrue(proposals().isEmpty());
    }

    @Test
    @DisplayName("Un lieu qui n'est pas publié est refusé")
    void unpublishedPlaceIsRefused() {
        when(places.requireUsable(eq(PLACE), any())).thenThrow(new ApiException("EVENT_PLACE_INVALID",
                "Ce lieu n'est pas disponible", HttpStatus.UNPROCESSABLE_ENTITY));

        EventRequest request = partnerRequest();
        request.setPlaceId(PLACE);

        ApiException refused = assertThrows(ApiException.class, () -> service.create(request, null, "owner-1"));
        assertEquals("EVENT_PLACE_INVALID", refused.getCode());
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, refused.getStatus());
        verify(events, never()).save(any());
    }

    @Test
    @DisplayName("Un lieu existant et un lieu proposé ensemble sont refusés")
    void bothPlacesAtOnceAreRefused() {
        EventRequest request = partnerRequest();
        request.setPlaceId(PLACE);
        request.setProposedPlace(proposedPlace());

        ApiException refused = assertThrows(ApiException.class, () -> service.create(request, null, "owner-1"));
        assertEquals("EVENT_PLACE_CONFLICT", refused.getCode());
        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
    }

    @Test
    @DisplayName("Aucun lieu du tout est refusé")
    void noPlaceAtAllIsRefused() {
        EventRequest request = partnerRequest();
        request.setLocationName(null);
        request.setLocationAddress(null);

        ApiException refused = assertThrows(ApiException.class, () -> service.create(request, null, "owner-1"));
        assertEquals("EVENT_PLACE_REQUIRED", refused.getCode());
        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
    }

    // -------------------------------------------------------- lieu proposé

    @Test
    @DisplayName("Un lieu proposé : l'événement porte l'adresse, et l'outbox annonce la proposition")
    void proposedPlaceCreatesTheEventAndTheProposal() throws Exception {
        EventRequest request = partnerRequest();
        request.setProposedPlace(proposedPlace());

        service.create(request, "corr-1", "owner-1");

        Event saved = captureSaved();
        // L'evenement est affichable tout de suite : il porte l'adresse du partenaire.
        assertNull(saved.getPlaceId());
        assertEquals("Bar des Sports", saved.getLocationName());
        assertEquals("Akwa, Douala", saved.getLocationAddress());
        assertEquals(ProposedPlaceStatus.PENDING, saved.getProposedPlaceStatus());

        List<EventOutboxMessage> proposals = proposals();
        assertEquals(1, proposals.size());
        var envelope = mapper.readTree(proposals.get(0).getPayload());
        assertEquals("event.place_proposed", envelope.get("eventType").asText());
        assertEquals(1, envelope.get("eventVersion").asInt());
        assertEquals("event-service", envelope.get("producer").asText());
        assertEquals("corr-1", envelope.get("correlationId").asText());
        var payload = envelope.get("payload");
        assertEquals(saved.getId().toString(), payload.get("eventId").asText());
        assertEquals(PARTNER.toString(), payload.get("partnerId").asText());
        assertEquals("Bar des Sports", payload.get("name").asText());
        assertEquals(4.05, payload.get("latitude").asDouble());
        // La cle Kafka est l'identifiant de l'evenement : les decisions restent ordonnees.
        assertEquals(saved.getId().toString(), proposals.get(0).getAggregateId());
    }

    @Test
    @DisplayName("Le lieu propose se suffit a lui-meme : le telephone n'envoie rien d'autre")
    void proposedPlaceAloneIsEnough() {
        EventRequest request = partnerRequest();
        // C'est exactement ce que le formulaire mobile envoie : le lieu propose, et
        // aucun champ de localisation libre.
        request.setLocationName(null);
        request.setLocationAddress(null);
        request.setLocationLatitude(null);
        request.setLocationLongitude(null);
        request.setProposedPlace(proposedPlace());

        service.create(request, null, "owner-1");

        Event saved = captureSaved();
        assertEquals("Bar des Sports", saved.getLocationName());
        assertEquals("Akwa, Douala", saved.getLocationAddress());
        assertEquals(4.05, saved.getLocationLatitude());
        assertEquals(ProposedPlaceStatus.PENDING, saved.getProposedPlaceStatus());
        assertEquals(1, proposals().size());
    }

    @Test
    @DisplayName("Une sortie d'explorateur ne propose pas de lieu")
    void explorerOutingNeverProposesAPlace() {
        EventRequest request = baseRequest();
        request.setCapacity(30);
        request.setProposedPlace(proposedPlace());

        service.create(request, null, "explorer-1");

        assertEquals(OrganizerType.EXPLORER, captureSaved().getOrganizerType());
        assertTrue(proposals().isEmpty());
    }

    // ------------------------------------------------------------ décisions

    @Test
    @DisplayName("MATCHED rattache l'événement au lieu reconnu")
    void matchedDecisionAttachesThePlace() {
        Event event = proposedEvent();
        when(events.findById(event.getId())).thenReturn(Optional.of(event));
        when(places.requireUsable(eq(PLACE), any())).thenReturn(summary("PUBLISHED"));

        service.applyPlaceDecision(event.getId(), PLACE, ProposedPlaceStatus.MATCHED);

        assertEquals(PLACE, event.getPlaceId());
        assertEquals(ProposedPlaceStatus.MATCHED, event.getProposedPlaceStatus());
        assertEquals("Hotel du Centre", event.getLocationName());
    }

    @Test
    @DisplayName("VALIDATED rattache l'événement au lieu entré au catalogue")
    void validatedDecisionAttachesThePlace() {
        Event event = proposedEvent();
        when(events.findById(event.getId())).thenReturn(Optional.of(event));
        when(places.requireUsable(eq(PLACE), any())).thenReturn(summary("PUBLISHED"));

        service.applyPlaceDecision(event.getId(), PLACE, ProposedPlaceStatus.VALIDATED);

        assertEquals(PLACE, event.getPlaceId());
        assertEquals(ProposedPlaceStatus.VALIDATED, event.getProposedPlaceStatus());
    }

    @Test
    @DisplayName("REJECTED garde l'adresse : c'est le lieu qui est refusé, pas l'événement")
    void rejectedDecisionKeepsTheAddress() {
        Event event = proposedEvent();
        when(events.findById(event.getId())).thenReturn(Optional.of(event));

        service.applyPlaceDecision(event.getId(), null, ProposedPlaceStatus.REJECTED);

        assertNull(event.getPlaceId());
        assertEquals(ProposedPlaceStatus.REJECTED, event.getProposedPlaceStatus());
        assertEquals("Bar des Sports", event.getLocationName());
        assertEquals("Akwa, Douala", event.getLocationAddress());
        assertEquals(EventStatus.PUBLISHED, event.getStatus());
    }

    @Test
    @DisplayName("Une décision sur un événement disparu ne casse rien")
    void decisionOnAnUnknownEventIsIgnored() {
        UUID unknown = UUID.randomUUID();
        when(events.findById(unknown)).thenReturn(Optional.empty());

        service.applyPlaceDecision(unknown, PLACE, ProposedPlaceStatus.VALIDATED);

        verify(events, never()).save(any());
    }

    // ------------------------------------------------------ verrou de vente

    @Test
    @DisplayName("Changer le lieu après la première vente est refusé")
    void placeIsLockedAfterTheFirstSale() {
        Event event = proposedEvent();
        event.setPlaceId(UUID.fromString("66666666-6666-4666-8666-666666666666"));
        when(events.findById(event.getId())).thenReturn(Optional.of(event));
        when(summaries.require(event.getId())).thenReturn(summary(1, 4, 100));

        EventUpdateRequest request = updateRequest();
        request.setPlaceId(PLACE);

        ApiException refused = assertThrows(ApiException.class,
                () -> service.update(event.getId(), request, null, "owner-1"));
        assertEquals("EVENT_LOCKED_AFTER_SALES", refused.getCode());
        assertTrue(((Map<?, ?>) refused.getDetails()).get("fields").toString().contains("placeId"));
    }

    @Test
    @DisplayName("Proposer un autre lieu après une vente est refusé aussi")
    void proposingAnotherPlaceAfterSalesIsRefused() {
        Event event = proposedEvent();
        when(events.findById(event.getId())).thenReturn(Optional.of(event));
        when(summaries.require(event.getId())).thenReturn(summary(1, 1, 100));

        EventUpdateRequest request = updateRequest();
        request.setProposedPlace(proposedPlace());

        ApiException refused = assertThrows(ApiException.class,
                () -> service.update(event.getId(), request, null, "owner-1"));
        assertEquals("EVENT_LOCKED_AFTER_SALES", refused.getCode());
        assertTrue(((Map<?, ?>) refused.getDetails()).get("fields").toString().contains("proposedPlace"));
    }

    @Test
    @DisplayName("Sans vente, le lieu se change encore")
    void placeStillChangesWithoutSales() {
        Event event = proposedEvent();
        when(events.findById(event.getId())).thenReturn(Optional.of(event));
        when(summaries.require(event.getId())).thenReturn(summary(1, 0, 100));
        when(places.requireUsable(eq(PLACE), any())).thenReturn(summary("PUBLISHED"));

        EventUpdateRequest request = updateRequest();
        request.setPlaceId(PLACE);

        service.update(event.getId(), request, null, "owner-1");

        assertEquals(PLACE, event.getPlaceId());
        assertEquals("Hotel du Centre", event.getLocationName());
        assertNull(event.getProposedPlaceStatus());
    }

    // --------------------------------------------------------------- outils

    private List<EventOutboxMessage> proposals() {
        ArgumentCaptor<EventOutboxMessage> captor = ArgumentCaptor.forClass(EventOutboxMessage.class);
        verify(outbox, org.mockito.Mockito.atLeast(0)).save(captor.capture());
        return captor.getAllValues().stream()
                .filter(message -> "event.place_proposed".equals(message.getEventType())).toList();
    }

    private Event captureSaved() {
        ArgumentCaptor<Event> captor = ArgumentCaptor.forClass(Event.class);
        verify(events, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        return captor.getValue();
    }

    private static PlaceSummaryClient.PlaceSummary summary(String status) {
        // G2.3. Le resume porte desormais le proprietaire. Nul ici : ces montages
        // eprouvent le STATUT, pas la propriete, et un lieu de reference importe
        // n'a pas de partenaire -- c'est le cas qui ne doit jamais etre refuse
        // pour propriete.
        return new PlaceSummaryClient.PlaceSummary(PLACE, "Hotel du Centre", "Bonanjo, Douala", "Douala",
                "CM", 4.0469, 9.6966, status, null);
    }

    private static TicketSummaryClient.Summary summary(int activeTypes, long issued, int totalQuantity) {
        return new TicketSummaryClient.Summary("event", activeTypes, issued, List.of(), totalQuantity);
    }

    private static ProposedPlaceRequest proposedPlace() {
        return new ProposedPlaceRequest("Bar des Sports", "Akwa, Douala", "Douala", 4.05, 9.70, null);
    }

    private EventRequest baseRequest() {
        EventRequest request = new EventRequest();
        request.setTitle("Concert au bord du fleuve");
        request.setDescription("Une soiree de musique live.");
        request.setStartAt(SOON);
        request.setEndAt(SOON.plusSeconds(10_800));
        request.setLocationName("Place du Gouvernement");
        request.setLocationAddress("Douala");
        request.setLocationLatitude(4.05);
        request.setLocationLongitude(9.70);
        return request;
    }

    private EventRequest partnerRequest() {
        EventRequest request = baseRequest();
        request.setOrganizerType(OrganizerType.PARTNER);
        request.setCapacity(100);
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

    private Event proposedEvent() {
        Event event = new Event();
        event.setId(UUID.randomUUID());
        event.setTitle("Concert au bord du fleuve");
        event.setOwnerUserId("owner-1");
        event.setPartnerId(PARTNER);
        event.setOrganizerType(OrganizerType.PARTNER);
        event.setStatus(EventStatus.PUBLISHED);
        event.setStartAt(SOON);
        event.setEndAt(SOON.plusSeconds(10_800));
        event.setCapacity(100);
        event.setRegisteredCount(0);
        event.setLocationName("Bar des Sports");
        event.setLocationAddress("Akwa, Douala");
        event.setLocationLatitude(4.05);
        event.setLocationLongitude(9.70);
        event.setProposedPlaceStatus(ProposedPlaceStatus.PENDING);
        return event;
    }
}
