package com.yeyamo_mobile.api.place_service.proposal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * La décision de l'administrateur rend le lieu visible, ou l'archive — et dans les
 * deux cas, elle prévient les événements qui l'avaient proposé.
 */
class PlaceValidationDecisionConsumerTests {

    private static final UUID PLACE = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final String EVENT_ONE = "11111111-1111-4111-8111-111111111111";
    private static final String OFFER = "22222222-2222-4222-8222-222222222222";

    /** Les deux sujets du lieu : l'evenement d'abord, l'offre ensuite. */
    private static final List<PlaceProposalPublisher.Subject> SUBJECTS = List.of(
            new PlaceProposalPublisher.Subject(PlaceEventProposal.EVENT, EVENT_ONE),
            new PlaceProposalPublisher.Subject(PlaceEventProposal.OFFER, OFFER));

    private final PlaceRepository places = mock(PlaceRepository.class);
    private final PlaceEventProposalRepository proposals = mock(PlaceEventProposalRepository.class);
    private final PlaceProposalPublisher publisher = mock(PlaceProposalPublisher.class);

    private PlaceValidationDecisionConsumer consumer;
    private Place place;

    @BeforeEach
    void setUp() {
        consumer = new PlaceValidationDecisionConsumer(new ObjectMapper(), places, proposals, publisher);
        place = new Place();
        place.setId(PLACE);
        place.setName("Bar des Sports");
        place.setStatus(PlaceStatus.PENDING);
        when(places.findById(PLACE)).thenReturn(Optional.of(place));
        when(places.save(any(Place.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(proposals.findByPlaceId(PLACE)).thenReturn(List.of(
                PlaceEventProposal.forEvent(EVENT_ONE, PLACE, null, false),
                PlaceEventProposal.forOffer(OFFER, PLACE, null, false)));
    }

    @Test
    @DisplayName("Un lieu validé devient public, et tous ses sujets sont prévenus")
    void approvalPublishesThePlaceAndNotifiesEveryEvent() throws Exception {
        consumer.consume(decision("place.validation_approved"));

        assertThat(place.getStatus()).isEqualTo(PlaceStatus.PUBLISHED);
        verify(publisher).validated(eq(PLACE), eq(SUBJECTS));
        verify(publisher, never()).rejected(any(), any());
    }

    @Test
    @DisplayName("Un lieu refusé est archivé, et les sujets gardent leur adresse")
    void rejectionArchivesThePlace() throws Exception {
        consumer.consume(decision("place.validation_rejected"));

        assertThat(place.getStatus()).isEqualTo(PlaceStatus.ARCHIVED);
        verify(publisher).rejected(eq(PLACE), eq(SUBJECTS));
        verify(publisher, never()).validated(any(), any());
    }

    @Test
    @DisplayName("Une décision rejouée ne republie rien")
    void replayedDecisionChangesNothing() throws Exception {
        place.setStatus(PlaceStatus.PUBLISHED);

        consumer.consume(decision("place.validation_approved"));

        verify(places, never()).save(any());
        verify(publisher, never()).validated(any(), any());
    }

    @Test
    @DisplayName("Un autre type d'événement administrateur est ignoré")
    void otherAdminEventsAreIgnored() throws Exception {
        consumer.consume(decision("partner.approved"));

        verify(places, never()).save(any());
    }

    @Test
    @DisplayName("Un lieu inconnu n'est pas une erreur")
    void unknownPlaceIsIgnored() throws Exception {
        when(places.findById(PLACE)).thenReturn(Optional.empty());

        consumer.consume(decision("place.validation_approved"));

        verify(places, never()).save(any());
        verify(publisher, never()).validated(any(), any());
    }

    private static String decision(String type) {
        return """
                {"eventId":"%s","eventType":"%s","eventVersion":1,
                 "payload":{"placeId":"%s","status":"APPROVED"}}"""
                .formatted(UUID.randomUUID(), type, PLACE);
    }
}
