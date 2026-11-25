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
import com.yeyamo_mobile.api.place_service.models.PlaceCategory;
import com.yeyamo_mobile.api.place_service.models.Region;
import com.yeyamo_mobile.api.place_service.repository.PlaceCategoryRepository;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * Un lieu signalé par un partenaire depuis son événement : rattaché s'il existe déjà,
 * réutilisé s'il a déjà été proposé, créé invisible sinon.
 *
 * <p>Le consommateur ne fait plus que lire le message ; le travail est celui de
 * {@link PlaceProposalIntake}, partagé avec les offres. Les tests passent donc par une
 * admission <strong>réelle</strong> branchée sur des dépôts simulés : c'est le
 * comportement complet qui est gardé, pas le découpage.</p>
 */
class EventPlaceProposalConsumerTests {

    private static final double LAT = 4.0469;
    private static final double LNG = 9.6966;
    private static final String EVENT = "11111111-1111-4111-8111-111111111111";
    private static final UUID PARTNER = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private final PlaceRepository places = mock(PlaceRepository.class);
    private final PlaceEventProposalRepository proposals = mock(PlaceEventProposalRepository.class);
    private final PlaceProposalPublisher publisher = mock(PlaceProposalPublisher.class);
    private final PlaceLocationResolver locations = mock(PlaceLocationResolver.class);
    private final PlaceCategoryRepository categories = mock(PlaceCategoryRepository.class);

    private EventPlaceProposalConsumer consumer;
    private City douala;

    @BeforeEach
    void setUp() {
        PlaceProposalIntake intake = new PlaceProposalIntake(places, proposals, publisher, locations, categories);
        consumer = new EventPlaceProposalConsumer(new ObjectMapper(), intake);
        douala = city();
        when(locations.resolve(any(), any(), any(), any())).thenReturn(Optional.of(douala));
        when(categories.findById(any())).thenReturn(Optional.empty());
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

        verify(publisher).matched(PlaceEventProposal.EVENT, EVENT, existing.getId());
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
        verify(publisher, never()).matched(anyString(), anyString(), any());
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
        // region_id et city_id_uuid sont NOT NULL : sans ces deux lignes, l'insertion
        // echouait et Kafka rejouait la proposition indefiniment.
        assertThat(place.getCity()).isEqualTo(douala);
        assertThat(place.getRegion()).isEqualTo(douala.getRegion());
        verify(publisher).validationRequested(eq(place),
                eq(List.of(new PlaceProposalPublisher.Subject(PlaceEventProposal.EVENT, EVENT))));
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
        when(proposals.existsById(new PlaceEventProposal.Key(PlaceEventProposal.EVENT, EVENT))).thenReturn(true);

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

    @Test
    @DisplayName("Sans ville connue dans le pays, aucun lieu n'est créé et l'événement est relâché")
    void withoutAnyCityTheProposalIsReleased() throws Exception {
        when(locations.resolve(any(), any(), any(), any())).thenReturn(Optional.empty());

        consumer.consume(proposal("Bar des Sports"));

        verify(places, never()).save(any());
        verify(proposals, never()).save(any());
        verify(publisher, never()).validationRequested(any(), any());
        // L'evenement cesse d'attendre : il garde son adresse et reste visible.
        verify(publisher).unplaceable(PlaceEventProposal.EVENT, EVENT);
    }

    @Test
    @DisplayName("La catégorie choisie par le partenaire est posée sur le lieu")
    void chosenCategoryIsApplied() throws Exception {
        PlaceCategory bar = new PlaceCategory();
        when(categories.findById(7L)).thenReturn(Optional.of(bar));

        consumer.consume(proposalWithCategory("Bar des Sports", "7"));

        ArgumentCaptor<Place> created = ArgumentCaptor.forClass(Place.class);
        verify(places).save(created.capture());
        assertThat(created.getValue().getCategory()).isEqualTo(bar);
    }

    @Test
    @DisplayName("Une catégorie illisible ne fait pas échouer la proposition")
    void unreadableCategoryIsIgnored() throws Exception {
        consumer.consume(proposalWithCategory("Bar des Sports", "pas-un-nombre"));

        ArgumentCaptor<Place> created = ArgumentCaptor.forClass(Place.class);
        verify(places).save(created.capture());
        assertThat(created.getValue().getCategory()).isNull();
    }

    private static City city() {
        Region region = new Region();
        region.setId(1L);
        region.setName("Littoral");
        region.setCountryCode("CM");
        City city = new City();
        city.setId(UUID.fromString("99999999-9999-4999-8999-999999999999"));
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

    private static String proposalWithCategory(String name, String categoryId) {
        return proposal(name).replace("\"name\":", "\"categoryId\":\"" + categoryId + "\",\"name\":");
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
