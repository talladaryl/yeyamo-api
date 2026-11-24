package com.yeyamo_mobile.api.event_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.yeyamo_mobile.api.event_service.dto.EventRequest;
import com.yeyamo_mobile.api.event_service.dto.EventStatusRequest;
import com.yeyamo_mobile.api.event_service.dto.EventUpdateRequest;
import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.OrganizerType;
import com.yeyamo_mobile.api.event_service.event.EventPublisher;
import com.yeyamo_mobile.api.event_service.exception.ApiException;
import com.yeyamo_mobile.api.event_service.models.Event;
import com.yeyamo_mobile.api.event_service.models.EventMedia;
import com.yeyamo_mobile.api.event_service.partner.PartnerStatusGuard;
import com.yeyamo_mobile.api.event_service.partner.TicketSummaryClient;
import com.yeyamo_mobile.api.event_service.repository.EventMediaRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRegistrationRepository;
import com.yeyamo_mobile.api.event_service.repository.EventRepository;

/**
 * Un événement de partenaire naît en brouillon, se publie par sa propre route, et se
 * ferme aux changements de date dès la première vente. Une sortie d'explorateur garde
 * exactement son comportement.
 */
class PartnerEventTests {

    private static final UUID PARTNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final Instant SOON = Instant.now().plusSeconds(86_400);

    private final EventRepository events = mock(EventRepository.class);
    private final EventPublisher publisher = mock(EventPublisher.class);
    private final PartnerStatusGuard partnerStatus = mock(PartnerStatusGuard.class);
    private final TicketSummaryClient summaries = mock(TicketSummaryClient.class);
    private final EventMediaRepository media = mock(EventMediaRepository.class);

    private EventService service;

    @BeforeEach
    void setUp() {
        service = new EventService(events, mock(EventRegistrationRepository.class), publisher, null, null, null,
                null, partnerStatus, summaries, media, null, null);
        when(events.save(any(Event.class))).thenAnswer(invocation -> {
            Event saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(UUID.randomUUID());
            }
            return saved;
        });
        when(partnerStatus.approvedPartnerId("owner-1")).thenReturn(PARTNER);
    }

    // ------------------------------------------------------------- création

    @Test
    @DisplayName("Un événement de partenaire naît en brouillon, avec le partenaire du serveur")
    void partnerEventIsCreatedAsDraft() {
        var response = service.create(partnerRequest(), null, "owner-1");

        assertEquals(EventStatus.DRAFT, response.status());
        Event saved = captureSaved();
        assertEquals(OrganizerType.PARTNER, saved.getOrganizerType());
        // L'identifiant du partenaire vient de la projection, pas du client :
        // EventRequest ne porte même pas de champ partnerId.
        assertEquals(PARTNER, saved.getPartnerId());
        assertEquals("owner-1", saved.getOwnerUserId());
    }

    @Test
    @DisplayName("Une sortie d'explorateur reste publiée immédiatement")
    void explorerOutingKeepsItsBehaviour() {
        EventRequest request = baseRequest();
        request.setCapacity(30);

        var response = service.create(request, null, "explorer-1");

        assertEquals(EventStatus.PUBLISHED, response.status());
        assertEquals(OrganizerType.EXPLORER, captureSaved().getOrganizerType());
    }

    @Test
    @DisplayName("La capacité est facultative pour un partenaire, obligatoire pour un explorateur")
    void capacityIsOptionalOnlyForPartners() {
        EventRequest partner = partnerRequest();
        partner.setCapacity(null);
        assertNull(service.create(partner, null, "owner-1").capacity());

        EventRequest explorer = baseRequest();
        explorer.setCapacity(null);
        ApiException refused = assertThrows(ApiException.class, () -> service.create(explorer, null, "explorer-1"));
        assertEquals("CAPACITY_REQUIRED", refused.getCode());
    }

    @Test
    @DisplayName("Un titre trop court et plus de cinq images sont refusés")
    void partnerEventFieldsAreValidated() {
        EventRequest shortTitle = partnerRequest();
        shortTitle.setTitle("ab");
        assertEquals("EVENT_TITLE_INVALID",
                assertThrows(ApiException.class, () -> service.create(shortTitle, null, "owner-1")).getCode());

        EventRequest tooMany = partnerRequest();
        tooMany.setMediaIds(List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
        assertEquals("EVENT_MEDIA_TOO_MANY",
                assertThrows(ApiException.class, () -> service.create(tooMany, null, "owner-1")).getCode());
    }

    // ---------------------------------------------------------- publication

    @Test
    @DisplayName("Publier sans type de billet ni image est refusé, et dit ce qui manque")
    void publishRequiresTicketTypeAndMedia() {
        Event draft = draftEvent();
        when(events.findByIdForUpdate(draft.getId())).thenReturn(Optional.of(draft));
        when(summaries.require(draft.getId())).thenReturn(summary(0, 0, 0));
        when(media.countByEventId(draft.getId())).thenReturn(0L);

        ApiException refused = assertThrows(ApiException.class, () -> service.publish(draft.getId(), "owner-1", null));

        assertEquals("EVENT_PUBLISH_REQUIREMENTS_MISSING", refused.getCode());
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, refused.getStatus());
        assertEquals(Map.of("missing", List.of("TICKET_TYPE", "MEDIA")), refused.getDetails());
    }

    @Test
    @DisplayName("Avec un type actif et une image, la publication passe")
    void publishSucceeds() {
        Event draft = draftEvent();
        when(events.findByIdForUpdate(draft.getId())).thenReturn(Optional.of(draft));
        when(summaries.require(draft.getId())).thenReturn(summary(1, 0, 50));
        when(media.countByEventId(draft.getId())).thenReturn(2L);

        assertEquals(EventStatus.PUBLISHED, service.publish(draft.getId(), "owner-1", null).status());
    }

    @Test
    @DisplayName("Le retour en brouillon est refusé dès la première vente")
    void unpublishIsRefusedAfterSales() {
        Event published = draftEvent();
        published.setStatus(EventStatus.PUBLISHED);
        when(events.findByIdForUpdate(published.getId())).thenReturn(Optional.of(published));
        when(summaries.require(published.getId())).thenReturn(summary(1, 3, 50));

        ApiException refused = assertThrows(ApiException.class,
                () -> service.unpublish(published.getId(), "owner-1", null));

        assertEquals("EVENT_LOCKED_AFTER_SALES", refused.getCode());
        assertEquals(Map.of("fields", List.of("status")), refused.getDetails());
    }

    @Test
    @DisplayName("Sans vente, le retour en brouillon passe")
    void unpublishSucceedsWithoutSales() {
        Event published = draftEvent();
        published.setStatus(EventStatus.PUBLISHED);
        when(events.findByIdForUpdate(published.getId())).thenReturn(Optional.of(published));
        when(summaries.require(published.getId())).thenReturn(summary(1, 0, 50));

        assertEquals(EventStatus.DRAFT, service.unpublish(published.getId(), "owner-1", null).status());
    }

    // --------------------------------------------------- verrous après vente

    @Test
    @DisplayName("Changer la date après une vente est refusé, et un administrateur passe")
    void dateIsLockedAfterSales() {
        Event published = publishedEvent();
        when(events.findById(published.getId())).thenReturn(Optional.of(published));
        when(events.findByIdForUpdate(published.getId())).thenReturn(Optional.of(published));
        when(summaries.require(published.getId())).thenReturn(summary(1, 5, 50));

        EventUpdateRequest request = updateRequest();
        request.setStartAt(SOON.plusSeconds(3600));

        ApiException refused = assertThrows(ApiException.class,
                () -> service.update(published.getId(), request, null, "owner-1"));
        assertEquals("EVENT_LOCKED_AFTER_SALES", refused.getCode());
        assertTrue(((Map<?, ?>) refused.getDetails()).get("fields").toString().contains("startAt"));

        // La voie administrateur n'est pas soumise au verrou.
        assertNotNull(service.updateStatus(published.getId(), cancelRequest(), null, "staff-1", true));
    }

    @Test
    @DisplayName("Une capacité sous les quantités déjà mises en vente est refusée")
    void capacityCannotFallBelowTicketQuantities() {
        Event published = publishedEvent();
        when(events.findById(published.getId())).thenReturn(Optional.of(published));
        when(summaries.require(published.getId())).thenReturn(summary(1, 0, 80));

        EventUpdateRequest request = updateRequest();
        request.setCapacity(50);

        ApiException refused = assertThrows(ApiException.class,
                () -> service.update(published.getId(), request, null, "owner-1"));
        assertEquals("EVENT_CAPACITY_BELOW_TICKET_QUANTITIES", refused.getCode());
    }

    @Test
    @DisplayName("Un partenaire ne peut pas annuler son événement")
    void partnerCannotCancel() {
        Event published = publishedEvent();
        when(events.findByIdForUpdate(published.getId())).thenReturn(Optional.of(published));

        ApiException refused = assertThrows(ApiException.class,
                () -> service.updateStatus(published.getId(), cancelRequest(), null, "owner-1", false));

        assertEquals("EVENT_CANCEL_ADMIN_ONLY", refused.getCode());
        assertEquals(HttpStatus.FORBIDDEN, refused.getStatus());
    }

    @Test
    @DisplayName("Billetterie muette : l'écriture est refusée en 503, la lecture rend un vendu inconnu")
    void unavailableSummaryRefusesWritesAndSoftensReads() {
        Event published = publishedEvent();
        when(events.findById(published.getId())).thenReturn(Optional.of(published));
        when(summaries.require(published.getId())).thenThrow(new ApiException("DEPENDENCY_UNAVAILABLE",
                "indisponible", HttpStatus.SERVICE_UNAVAILABLE));
        when(summaries.find(published.getId())).thenReturn(Optional.empty());
        when(events.findByPartnerIdOrderByStartAtDesc(PARTNER)).thenReturn(List.of(published));

        ApiException refused = assertThrows(ApiException.class,
                () -> service.update(published.getId(), updateRequest(), null, "owner-1"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, refused.getStatus());

        var listed = service.organizedByPartner("owner-1", "upcoming");
        assertEquals(1, listed.size());
        assertNull(listed.get(0).soldCount());
    }

    // ------------------------------------------------------------- portées

    @Test
    @DisplayName("Les portées séparent à venir, brouillons et passés")
    void scopesSplitTheList() {
        Event draft = draftEvent();
        Event upcoming = publishedEvent();
        Event finished = publishedEvent();
        finished.setStartAt(Instant.now().minusSeconds(7200));
        finished.setEndAt(Instant.now().minusSeconds(3600));
        when(events.findByPartnerIdOrderByStartAtDesc(PARTNER)).thenReturn(List.of(draft, upcoming, finished));
        when(summaries.find(any())).thenReturn(Optional.of(summary(1, 4, 50)));

        assertEquals(List.of(upcoming.getId()),
                service.organizedByPartner("owner-1", "upcoming").stream().map(item -> item.id()).toList());
        assertEquals(List.of(draft.getId()),
                service.organizedByPartner("owner-1", "draft").stream().map(item -> item.id()).toList());

        var past = service.organizedByPartner("owner-1", "past");
        assertEquals(List.of(finished.getId()), past.stream().map(item -> item.id()).toList());
        // L'état terminé est déduit à la lecture : rien ne l'écrit en base.
        assertEquals(EventStatus.COMPLETED, past.get(0).presentedStatus());
        assertEquals(EventStatus.PUBLISHED, past.get(0).status());
        assertEquals(4L, past.get(0).soldCount());
    }

    // --------------------------------------------------------------- outils

    private Event captureSaved() {
        org.mockito.ArgumentCaptor<Event> captor = org.mockito.ArgumentCaptor.forClass(Event.class);
        org.mockito.Mockito.verify(events, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        return captor.getValue();
    }

    private static TicketSummaryClient.Summary summary(int activeTypes, long issued, int totalQuantity) {
        return new TicketSummaryClient.Summary("event", activeTypes, issued, List.of(), totalQuantity);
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
        request.setMediaIds(List.of(UUID.randomUUID()));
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

    private EventStatusRequest cancelRequest() {
        EventStatusRequest request = new EventStatusRequest();
        request.setStatus(EventStatus.CANCELLED);
        return request;
    }

    private Event draftEvent() {
        Event event = new Event();
        event.setId(UUID.randomUUID());
        event.setTitle("Concert au bord du fleuve");
        event.setOwnerUserId("owner-1");
        event.setPartnerId(PARTNER);
        event.setOrganizerType(OrganizerType.PARTNER);
        event.setStatus(EventStatus.DRAFT);
        event.setStartAt(SOON);
        event.setEndAt(SOON.plusSeconds(10_800));
        event.setCapacity(100);
        event.setRegisteredCount(0);
        return event;
    }

    private Event publishedEvent() {
        Event event = draftEvent();
        event.setStatus(EventStatus.PUBLISHED);
        return event;
    }

    /** Repère la constante de la galerie, pour que le test échoue si elle change. */
    @Test
    void galleryMaximumIsFive() {
        assertEquals(5, EventMedia.MAXIMUM);
    }
}
