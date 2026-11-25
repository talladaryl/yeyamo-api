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
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.City;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.models.Region;
import com.yeyamo_mobile.api.place_service.repository.PlaceCategoryRepository;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * Une offre réservable signale un lieu exactement comme un événement — et au même
 * endroit, les deux partagent le même lieu à valider.
 */
class OfferPlaceProposalConsumerTests {

    private static final double LAT = 4.0469;
    private static final double LNG = 9.6966;
    private static final String OFFER = "33333333-3333-4333-8333-333333333333";
    private static final String EVENT = "11111111-1111-4111-8111-111111111111";
    private static final UUID PARTNER = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private final PlaceRepository places = mock(PlaceRepository.class);
    private final PlaceEventProposalRepository proposals = mock(PlaceEventProposalRepository.class);
    private final PlaceProposalPublisher publisher = mock(PlaceProposalPublisher.class);
    private final PlaceLocationResolver locations = mock(PlaceLocationResolver.class);
    private final PlaceCategoryRepository categories = mock(PlaceCategoryRepository.class);

    private OfferPlaceProposalConsumer consumer;

    @BeforeEach
    void setUp() {
        PlaceProposalIntake intake = new PlaceProposalIntake(places, proposals, publisher, locations, categories);
        consumer = new OfferPlaceProposalConsumer(new ObjectMapper(), intake);
        when(locations.resolve(any(), any(), any(), any())).thenReturn(Optional.of(city()));
        when(categories.findById(any())).thenReturn(Optional.empty());
        when(places.save(any(Place.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(places.existsBySlug(anyString())).thenReturn(false);
        when(proposals.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(proposals.findByPlaceId(any())).thenReturn(List.of());
        when(places.findNearbyDuplicateCandidates(anyDouble(), anyDouble(), anyDouble())).thenReturn(List.of());
    }

    @Test
    @DisplayName("Un lieu proposé par une offre entre dans la file de validation, marqué OFFER")
    void offerProposalEntersTheQueue() throws Exception {
        consumer.consume(proposal("Restaurant du Port"));

        ArgumentCaptor<Place> created = ArgumentCaptor.forClass(Place.class);
        verify(places).save(created.capture());
        assertThat(created.getValue().getStatus()).isEqualTo(PlaceStatus.PENDING);
        assertThat(created.getValue().isClaimed()).isFalse();
        // L'origine distingue une offre d'un evenement, pour la console.
        assertThat(created.getValue().getSource()).isEqualTo("PARTNER_OFFER");

        ArgumentCaptor<PlaceEventProposal> saved = ArgumentCaptor.forClass(PlaceEventProposal.class);
        verify(proposals).save(saved.capture());
        assertThat(saved.getValue().getSubjectType()).isEqualTo(PlaceEventProposal.OFFER);
        assertThat(saved.getValue().getSubjectId()).isEqualTo(OFFER);
        verify(publisher).validationRequested(eq(created.getValue()),
                eq(List.of(new PlaceProposalPublisher.Subject(PlaceEventProposal.OFFER, OFFER))));
    }

    @Test
    @DisplayName("Une offre et un événement au même endroit réutilisent le même lieu proposé")
    void offerAndEventShareTheSamePendingPlace() throws Exception {
        Place pending = place("Restaurant du Port", PlaceStatus.PENDING, LAT, LNG);
        when(places.findNearbyDuplicateCandidates(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(List.of(pending));
        // L'evenement a deja propose ce lieu.
        when(proposals.findByPlaceId(pending.getId()))
                .thenReturn(List.of(PlaceEventProposal.forEvent(EVENT, pending.getId(), PARTNER, false)));

        consumer.consume(proposal("Restaurant du Port"));

        // Aucun second lieu a valider.
        verify(places, never()).save(any());
        ArgumentCaptor<List<PlaceProposalPublisher.Subject>> subjects = captor();
        verify(publisher).validationRequested(eq(pending), subjects.capture());
        assertThat(subjects.getValue()).containsExactly(
                new PlaceProposalPublisher.Subject(PlaceEventProposal.EVENT, EVENT),
                new PlaceProposalPublisher.Subject(PlaceEventProposal.OFFER, OFFER));
    }

    @Test
    @DisplayName("Un lieu publié proche : l'offre y est rattachée, rien n'est créé")
    void publishedPlaceIsMatched() throws Exception {
        Place existing = place("Restaurant du Port", PlaceStatus.PUBLISHED, LAT + 0.0005, LNG);
        when(places.findNearbyDuplicateCandidates(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(List.of(existing));

        consumer.consume(proposal("restaurant du port"));

        verify(publisher).matched(PlaceEventProposal.OFFER, OFFER, existing.getId());
        verify(places, never()).save(any());
    }

    @Test
    @DisplayName("Une offre rejouée ne crée rien")
    void replayedOfferIsIgnored() throws Exception {
        when(proposals.existsById(new PlaceEventProposal.Key(PlaceEventProposal.OFFER, OFFER))).thenReturn(true);

        consumer.consume(proposal("Restaurant du Port"));

        verify(places, never()).save(any());
        verify(proposals, never()).save(any());
    }

    @Test
    @DisplayName("Un événement d'offre d'un autre type est ignoré")
    void otherOfferEventsAreIgnored() throws Exception {
        consumer.consume("""
                {"eventId":"%s","eventType":"offer.created","payload":{"offerId":"%s"}}"""
                .formatted(UUID.randomUUID(), OFFER));

        verify(places, never()).save(any());
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<List<PlaceProposalPublisher.Subject>> captor() {
        return ArgumentCaptor.forClass(List.class);
    }

    private static City city() {
        Region region = new Region();
        region.setId(1L);
        region.setName("Littoral");
        region.setCountryCode("CM");
        City city = new City();
        city.setId(UUID.randomUUID());
        city.setName("Douala");
        city.setRegion(region);
        city.setLatitude(LAT);
        city.setLongitude(LNG);
        return city;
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
                {"eventId":"%s","eventType":"offer.place_proposed","eventVersion":1,
                 "payload":{"subjectType":"OFFER","offerId":"%s","partnerId":"%s","ownerUserId":"owner-1",
                            "name":"%s","address":"Bonanjo, Douala","city":"Douala","countryCode":"CM",
                            "latitude":%s,"longitude":%s}}"""
                .formatted(UUID.randomUUID(), OFFER, PARTNER, name, LAT, LNG);
    }
}
