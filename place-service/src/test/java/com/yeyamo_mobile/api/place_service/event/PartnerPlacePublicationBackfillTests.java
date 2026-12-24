package com.yeyamo_mobile.api.place_service.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.PartnerReadModel;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.repository.PartnerReadModelRepository;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * T2-B 1.6. Le rattrapage de publication des etablissements partenaires.
 *
 * <p>Jusqu'a T2-B, l'application envoyait {@code status: 'DRAFT'} en dur : un
 * etablissement cree par un partenaire approuve restait brouillon, donc
 * invisible partout et absent de toute file de validation. Ce rattrapage publie
 * ces lieux-la, et eux seuls.</p>
 *
 * <p><strong>Ces tests echouaient avant la correction</strong> : le rattrapage
 * n'existait pas.</p>
 */
class PartnerPlacePublicationBackfillTests {
    private PlaceRepository places;
    private PartnerReadModelRepository partners;
    private PlacePublicationBackfillRepository marks;
    private PlaceEventPublisher events;
    private PartnerPlacePublicationBackfill backfill;

    private final UUID approvedPartner = UUID.randomUUID();
    private final UUID suspendedPartner = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        places = mock(PlaceRepository.class);
        partners = mock(PartnerReadModelRepository.class);
        marks = mock(PlacePublicationBackfillRepository.class);
        events = mock(PlaceEventPublisher.class);
        backfill = new PartnerPlacePublicationBackfill(places, partners, marks, events);
        when(marks.existsById(anyString())).thenReturn(false);
        when(places.save(any(Place.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(partners.findById(approvedPartner)).thenReturn(Optional.of(partner("APPROVED")));
        when(partners.findById(suspendedPartner)).thenReturn(Optional.of(partner("SUSPENDED")));
    }

    private static PartnerReadModel partner(String status) {
        return new PartnerReadModel(UUID.randomUUID(), "5", status, java.time.Instant.now());
    }

    private static Place place(PlaceStatus status, UUID partnerId) {
        Place place = new Place();
        place.setId(UUID.randomUUID());
        place.setStatus(status);
        place.setPartnerId(partnerId);
        return place;
    }

    @Test
    @DisplayName("un brouillon d'un partenaire approuvé est publié et réindexé")
    void aDraftOfAnApprovedPartnerIsPublishedAndReindexed() {
        Place draft = place(PlaceStatus.DRAFT, approvedPartner);
        when(places.findByStatus(PlaceStatus.DRAFT)).thenReturn(List.of(draft));

        assertEquals(1, backfill.publishOnce());

        assertEquals(PlaceStatus.PUBLISHED, draft.getStatus());
        assertTrue(draft.isClaimed(), "le lieu appartient désormais à son partenaire");
        // La republication est ce qui refait traverser la chaîne d'indexation.
        verify(events).publishUpdated(draft);
    }

    @Test
    @DisplayName("une proposition en attente n'est jamais publiée à la place d'un humain")
    void aPendingProposalIsNeverPublished() {
        Place pending = place(PlaceStatus.PENDING, approvedPartner);
        when(places.findByStatus(PlaceStatus.DRAFT)).thenReturn(List.of());

        assertEquals(0, backfill.publishOnce());
        assertFalse(backfill.deservesPublication(pending));
        verify(events, never()).publishUpdated(any());
    }

    @Test
    @DisplayName("un brouillon sans partenaire reste un brouillon")
    void aDraftWithoutAPartnerStaysADraft() {
        Place orphan = place(PlaceStatus.DRAFT, null);
        when(places.findByStatus(PlaceStatus.DRAFT)).thenReturn(List.of(orphan));

        assertEquals(0, backfill.publishOnce());

        assertEquals(PlaceStatus.DRAFT, orphan.getStatus());
        verify(events, never()).publishUpdated(any());
    }

    @Test
    @DisplayName("un partenaire qui n'est plus approuvé ne voit rien publié")
    void aPartnerNoLongerApprovedGetsNothingPublished() {
        Place draft = place(PlaceStatus.DRAFT, suspendedPartner);
        when(places.findByStatus(PlaceStatus.DRAFT)).thenReturn(List.of(draft));

        assertEquals(0, backfill.publishOnce());

        assertEquals(PlaceStatus.DRAFT, draft.getStatus(),
                "publier contournerait la décision de l'administration");
    }

    @Test
    @DisplayName("un partenaire inconnu de la projection ne débloque rien")
    void anUnknownPartnerUnlocksNothing() {
        UUID unknown = UUID.randomUUID();
        when(partners.findById(unknown)).thenReturn(Optional.empty());
        Place draft = place(PlaceStatus.DRAFT, unknown);
        when(places.findByStatus(PlaceStatus.DRAFT)).thenReturn(List.of(draft));

        assertEquals(0, backfill.publishOnce());
        assertEquals(PlaceStatus.DRAFT, draft.getStatus());
    }

    @Test
    @DisplayName("le rattrapage ne part qu'une fois, même après redémarrage")
    void theBackfillRunsOnlyOnce() {
        when(marks.existsById(anyString())).thenReturn(true);

        assertEquals(0, backfill.publishOnce());

        verify(places, never()).findByStatus(any());
        verify(marks, never()).save(any());
    }

    @Test
    @DisplayName("la publication ÉMET bien l'événement qui fait suivre la chaîne d'indexation")
    void thePublicationEmitsTheEventThatFeedsTheIndexingChain() throws Exception {
        /*
         * T2-B, complément à la phase 1. Un `UPDATE` en base ne suffirait PAS :
         * il laisserait les lieux publiés mais invisibles dans Explorer, parce
         * que l'index de découverte ne connaît un lieu que par la chaîne
         * `place.updated` → catalog-service → `catalog.asset.synchronized` →
         * `DiscoveryEventConsumer`. Ce test utilise le VRAI publicateur et
         * vérifie ce qui part réellement dans la table d'attente : le type
         * d'événement, et le statut `PUBLISHED` que l'indexeur exige pour
         * activer le document.
         */
        com.yeyamo_mobile.api.place_service.outbox.PlaceOutboxRepository outbox =
                mock(com.yeyamo_mobile.api.place_service.outbox.PlaceOutboxRepository.class);
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        PlaceEventPublisher realPublisher = new PlaceEventPublisher(mapper, outbox);
        PartnerPlacePublicationBackfill withRealPublisher =
                new PartnerPlacePublicationBackfill(places, partners, marks, realPublisher);

        Place draft = place(PlaceStatus.DRAFT, approvedPartner);
        draft.setName("Chez Nkolo");
        draft.setSlug("chez-nkolo");
        when(places.findByStatus(PlaceStatus.DRAFT)).thenReturn(List.of(draft));

        assertEquals(1, withRealPublisher.publishOnce());

        org.mockito.ArgumentCaptor<com.yeyamo_mobile.api.place_service.outbox.PlaceOutboxMessage> sent =
                org.mockito.ArgumentCaptor.forClass(com.yeyamo_mobile.api.place_service.outbox.PlaceOutboxMessage.class);
        verify(outbox).save(sent.capture());
        assertEquals("place.updated", sent.getValue().getEventType(),
                "c'est ce type que catalog-service recopie en actif de catalogue");
        assertTrue(sent.getValue().getPayload().contains("\"status\":\"PUBLISHED\""),
                "sans PUBLISHED dans la charge utile, l'indexeur laisse le document inactif");
        assertEquals(draft.getId().toString(), sent.getValue().getAggregateId());
    }

    @Test
    @DisplayName("le marqueur est écrit même quand il n'y a rien à publier")
    void theMarkerIsWrittenEvenWithNothingToPublish() {
        when(places.findByStatus(PlaceStatus.DRAFT)).thenReturn(List.of());

        assertEquals(0, backfill.publishOnce());

        verify(marks).save(any(PlacePublicationBackfillEntity.class));
    }
}
