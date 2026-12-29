package com.yeyamo_mobile.api.place_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.place_service.dto.PlaceRequest;
import com.yeyamo_mobile.api.place_service.dto.PlaceResponse;
import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.event.PlaceEventPublisher;
import com.yeyamo_mobile.api.place_service.exception.ApiException;
import com.yeyamo_mobile.api.place_service.models.City;
import com.yeyamo_mobile.api.place_service.models.PartnerReadModel;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.models.PlaceCategory;
import com.yeyamo_mobile.api.place_service.models.Region;
import com.yeyamo_mobile.api.place_service.repository.PartnerReadModelRepository;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * F0.2 - Un second envoi ne cree jamais un second lieu.
 *
 * <p><strong>Ce que la production a montre, le 28/12.</strong> Le lieu
 * « Falaise A » a ete cree a 12:03:50. La personne a vu « Creation impossible »
 * quatre fois : le mobile avait abandonne a 12:03:47 (delai client de 16 s), la
 * passerelle a rendu 503 a 12:03:49 apres 18 140 ms, puis les essais suivants ont
 * rendu 500 (12:03:56) et trois fois 409 {@code PLACE_SLUG_EXISTS}. Aucun doublon
 * ce jour-la -- mais par chance : deux essais concurrents dont aucun n'avait
 * encore ecrit en auraient produit un.</p>
 *
 * <p><strong>La cle est lue AVANT toute ecriture</strong>, et meme avant les
 * controles de partenaire et de media : un rejeu n'a pas a repayer dix-neuf
 * secondes d'appels internes pour s'entendre dire ce qu'il sait deja.</p>
 */
class PlaceCreationIsIdempotentTest {

    private PlaceRepository places;
    private PartnerReadModelRepository partners;
    private PlaceEventPublisher publisher;
    private PlaceService service;

    private final UUID partnerId = UUID.randomUUID();
    private static final String KEY = "mobile-1798459411022-kiirsriz";

    private Region region;
    private City city;

    @BeforeEach
    void setUp() {
        places = mock(PlaceRepository.class);
        RegionService regions = mock(RegionService.class);
        CityService cities = mock(CityService.class);
        CategoryService categories = mock(CategoryService.class);
        publisher = mock(PlaceEventPublisher.class);
        partners = mock(PartnerReadModelRepository.class);
        service = new PlaceService(places, regions, cities, mock(DistrictService.class), categories,
                publisher, partners);

        region = new Region();
        region.setId(1L);
        region.setName("Centre");
        region.setSlug("centre");
        region.setCountryCode("CM");
        city = new City();
        city.setId(UUID.randomUUID());
        city.setName("Yaounde 1");
        city.setSlug("yaounde-1");
        city.setRegion(region);
        city.setActive(true);
        PlaceCategory category = new PlaceCategory();
        category.setId(7L);
        category.setName("Restaurant");
        category.setSlug("restaurant");

        when(regions.getEntityById(1L)).thenReturn(region);
        when(cities.getEntityById(city.getId())).thenReturn(city);
        when(categories.getById(7L)).thenReturn(category);
        when(places.existsBySlug(any())).thenReturn(false);
        when(places.findDetailedById(any())).thenReturn(Optional.empty());
        when(places.saveAndFlush(any(Place.class))).thenAnswer(invocation -> {
            Place saved = invocation.getArgument(0);
            if (saved.getId() == null) saved.setId(UUID.randomUUID());
            return saved;
        });

        PartnerReadModel partner = new PartnerReadModel(partnerId, "auth-5", "APPROVED", java.time.Instant.now());
        when(partners.findById(partnerId)).thenReturn(Optional.of(partner));

        this.cityId = city.getId();
    }

    private UUID cityId;

    private PlaceRequest request() {
        PlaceRequest request = new PlaceRequest();
        request.setPartnerId(partnerId);
        request.setCategoryId(7L);
        request.setRegionId(1L);
        request.setCityId(cityId);
        request.setName("Falaise A");
        request.setAddress("Yaounde 1");
        request.setLatitude(3.87);
        request.setLongitude(11.52);
        PlaceRequest.PlaceMediaRequest cover = new PlaceRequest.PlaceMediaRequest();
        cover.setMediaId(UUID.randomUUID());
        cover.setType(com.yeyamo_mobile.api.place_service.enums.MediaType.IMAGE);
        request.setMedia(java.util.List.of(cover));
        return request;
    }

    @Test
    @DisplayName("un second envoi avec la meme cle rend le lieu deja cree")
    void asecondSendWithTheSameKeyReturnsTheExistingPlace() {
        Place already = new Place();
        already.setId(UUID.randomUUID());
        already.setName("Falaise A");
        already.setStatus(PlaceStatus.PUBLISHED);
        already.setIdempotencyKey(KEY);
        already.setPartnerId(partnerId);
        // PlaceResponse lit la geographie : un lieu sans region ne se projette pas.
        already.setRegion(region);
        already.setCity(city);
        when(places.findByPartnerIdAndIdempotencyKey(partnerId, KEY)).thenReturn(Optional.of(already));

        PlaceResponse response = service.create(request(), "auth-5", KEY);

        assertNotNull(response);
        assertEquals(already.getId(), response.id());
        // RIEN n'est ecrit, et aucun evenement n'est republie.
        verify(places, never()).saveAndFlush(any(Place.class));
        verify(publisher, never()).publishCreated(any());
    }

    /**
     * Le rejeu ne repaie pas les appels internes.
     *
     * <p>C'est le point qui compte pour la personne : le 28/12, chaque essai
     * repartait pour dix-neuf secondes. La cle est lue avant meme le controle du
     * partenaire -- verifie ici par l'absence de tout appel a partner-service.</p>
     */
    @Test
    @DisplayName("un rejeu ne refait aucun appel interne")
    void areplayDoesNotRepeatTheInternalCalls() {
        Place already = new Place();
        already.setId(UUID.randomUUID());
        already.setPartnerId(partnerId);
        // PlaceResponse lit la geographie : un lieu sans region ne se projette pas.
        already.setRegion(region);
        already.setCity(city);
        already.setIdempotencyKey(KEY);
        when(places.findByPartnerIdAndIdempotencyKey(partnerId, KEY)).thenReturn(Optional.of(already));

        service.create(request(), "auth-5", KEY);

        verify(partners, never()).findById(any());
    }

    @Test
    @DisplayName("la cle est enregistree sur le lieu cree")
    void thekeyIsStoredOnTheCreatedPlace() {
        when(places.findByPartnerIdAndIdempotencyKey(partnerId, KEY)).thenReturn(Optional.empty());

        service.create(request(), "auth-5", KEY);

        org.mockito.ArgumentCaptor<Place> saved = org.mockito.ArgumentCaptor.forClass(Place.class);
        verify(places).saveAndFlush(saved.capture());
        assertEquals(KEY, saved.getValue().getIdempotencyKey(),
                "sans la cle en base, le rejeu suivant ne trouverait rien");
    }

    /**
     * Sans cle, le comportement d'avant est intact.
     *
     * <p>La route d'administration et les anciens clients n'envoient rien : ils ne
     * doivent pas changer de comportement.</p>
     */
    @Test
    @DisplayName("sans cle de tentative, rien ne change")
    void withoutAKeyNothingChanges() {
        PlaceResponse response = service.create(request(), "auth-5", null);

        assertNotNull(response);
        verify(places, never()).findByPartnerIdAndIdempotencyKey(any(), anyString());
        verify(places).saveAndFlush(any(Place.class));
    }

    @Test
    @DisplayName("une cle vide ou en espaces vaut absence de cle")
    void ablankKeyCountsAsNoKey() {
        service.create(request(), "auth-5", "   ");
        verify(places, never()).findByPartnerIdAndIdempotencyKey(any(), anyString());
    }

    /**
     * La lecture par cle est reservee au proprietaire du partenaire.
     *
     * <p>404 dans TOUS les cas de refus -- partenaire inconnu, partenaire d'autrui,
     * aucune creation sous cette cle : la meme regle qu'en AP 2.1 b, ne jamais
     * reveler l'existence d'une ressource d'autrui.</p>
     */
    @Test
    @DisplayName("la lecture par cle refuse un autre compte, et de la meme facon")
    void thelookupRefusesAnotherAccountIndistinguishably() {
        when(places.findByPartnerIdAndIdempotencyKey(eq(partnerId), anyString()))
                .thenReturn(Optional.of(new Place()));

        ApiException someoneElse = assertThrows(ApiException.class,
                () -> service.findByIdempotencyKeyAuthorized(partnerId, KEY, "auth-55"));
        ApiException unknownKey = assertThrows(ApiException.class,
                () -> service.findByIdempotencyKeyAuthorized(UUID.randomUUID(), KEY, "auth-5"));

        assertEquals(org.springframework.http.HttpStatus.NOT_FOUND, someoneElse.getStatus());
        assertEquals(someoneElse.getStatus(), unknownKey.getStatus());
        assertEquals(someoneElse.getCode(), unknownKey.getCode());
        assertEquals(someoneElse.getMessage(), unknownKey.getMessage());
    }
}
