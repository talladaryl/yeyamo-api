package com.yeyamo_mobile.api.place_service.proposal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * Un lieu signalé par un partenaire depuis son événement : rattaché s'il existe déjà,
 * réutilisé s'il a déjà été proposé, créé invisible sinon.
 */
class EventPlaceProposalConsumerTests {

    private static final double LAT = 4.0469;
    private static final double LNG = 9.6966;
    private static final String EVENT = "11111111-1111-4111-8111-111111111111";
    private static final UUID PARTNER = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private final PlaceRepository places = mock(PlaceRepository.class);
    private final PlaceEventProposalRepository proposals = mock(PlaceEventProposalRepository.class);
    private final PlaceProposalPublisher publisher = mock(PlaceProposalPublisher.class);

    private EventPlaceProposalConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new EventPlaceProposalConsumer(new ObjectMapper(), places, proposals, publisher);
        when(places.save(any(Place.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(places.existsBySlug(anyString())).thenReturn(false);
        when(proposals.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(proposals.findByPlaceId(any())).thenReturn(List.of());
        when(places.findNearbyDuplicateCandidates(anyDouble(), anyDouble(), anyDouble())).thenReturn(List.of());
    }

    @Test
    @DisplayName("Un lieu publié proche et de même nom : l'événement y est rattaché, rien n'est créé")
    void publishedDuplicateIsMatched() throws Exception {
        Place existing = place("Hôtel du Centre", PlaceStatus.PUBLISHED, LAT + 0.00072, LNG);
        when(places.findNearbyDuplicateCandidates(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(List.of(existing));

        consumer.consume(proposal("hotel du centre"));

        verify(publisher).matched(EVENT, existing.getId());
        verify(places, never()).save(any());
        verify(publisher, never()).validationRequested(any(), any());
    }

    @Test
    @DisplayName("Même nom mais à 150 m : un nouveau lieu est créé")
    void distantSameNameCreatesANewPlace() throws Exception {
        Place faraway = place("Hôtel du Centre", PlaceStatus.PUBLISHED, LAT + 0.00135, LNG);
        when(places.findNearbyDuplicateCandidates(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(List.of(faraway));

        consumer.consume(proposal("Hôtel du Centre"));

        ArgumentCaptor<Place> created = ArgumentCaptor.forClass(Place.class);
        verify(places).save(created.capture());
        assertThat(created.getValue().getStatus()).isEqualTo(PlaceStatus.PENDING);
        verify(publisher, never()).matched(anyString(), any());
    }

    @Test
    @DisplayName("Un lieu créé est invisible du public, non revendiqué, et vient d'un événement")
    void createdPlaceIsInvisibleAndUnclaimed() throws Exception {
        consumer.consume(proposal("Bar des Sports"));

        ArgumentCaptor<Place> created = ArgumentCaptor.forClass(Place.class);
        verify(places).save(created.capture());
        Place place = created.getValue();
        // Toutes les lectures publiques filtrent sur PUBLISHED : PENDING est donc
        // invisible des listes, de la recherche et de la carte.
        assertThat(place.getStatus()).isEqualTo(PlaceStatus.PENDING);
        assertThat(place.isClaimed()).isFalse();
        assertThat(place.getSource()).isEqualTo("PARTNER_EVENT");
        assertThat(place.getProposedByPartnerId()).isEqualTo(PARTNER);
        assertThat(place.isVerified()).isFalse();
        assertThat(place.getSlug()).isEqualTo("bar-des-sports");
        verify(publisher).validationRequested(eq(place), eq(List.of(EVENT)));
    }

    @Test
    @DisplayName("Une seconde proposition identique réutilise le lieu déjà en attente")
    void secondIdenticalProposalReusesThePendingPlace() throws Exception {
        Place pending = place("Bar des Sports", PlaceStatus.PENDING, LAT, LNG);
        when(places.findNearbyDuplicateCandidates(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(List.of(pending));

        consumer.consume(proposal("Bar des Sports"));

        // Deux partenaires qui signalent le meme bar ne creent pas deux lieux a valider.
        verify(places, never()).save(any());
        verify(publisher).validationRequested(eq(pending), any());
    }

    @Test
    @DisplayName("Un événement rejoué ne crée rien")
    void replayedEventIsIgnored() throws Exception {
        when(proposals.existsById(EVENT)).thenReturn(true);

        consumer.consume(proposal("Bar des Sports"));

        verify(places, never()).save(any());
        verify(proposals, never()).save(any());
        verify(publisher, never()).validationRequested(any(), any());
    }

    @Test
    @DisplayName("Un autre type d'événement est ignoré")
    void otherEventTypesAreIgnored() throws Exception {
        consumer.consume("""
                {"eventId":"%s","eventType":"event.created","payload":{"eventId":"%s"}}"""
                .formatted(UUID.randomUUID(), EVENT));

        verify(places, never()).save(any());
    }

    @Test
    @DisplayName("Une proposition sans coordonnées est ignorée plutôt que créée de travers")
    void incompleteProposalIsIgnored() throws Exception {
        consumer.consume("""
                {"eventId":"%s","eventType":"event.place_proposed",
                 "payload":{"eventId":"%s","name":"Sans coordonnees"}}"""
                .formatted(UUID.randomUUID(), EVENT));

        verify(places, never()).save(any());
        verify(proposals, never()).save(any());
    }

    private static Place place(String name, PlaceStatus status, double latitude, double longitude) {
        Place place = new Place();
        place.setId(UUID.randomUUID());
        place.setName(name);
        place.setStatus(status);
        place.setLatitude(latitude);
        place.setLongitude(longitude);
        return place;
    }

    private static String proposal(String name) {
        return """
                {"eventId":"%s","eventType":"event.place_proposed","eventVersion":1,
                 "payload":{"eventId":"%s","partnerId":"%s","ownerUserId":"owner-1","name":"%s",
                            "address":"Bonanjo, Douala","city":"Douala","countryCode":"CM",
                            "latitude":%s,"longitude":%s}}"""
                .formatted(UUID.randomUUID(), EVENT, PARTNER, name, LAT, LNG);
    }
}
