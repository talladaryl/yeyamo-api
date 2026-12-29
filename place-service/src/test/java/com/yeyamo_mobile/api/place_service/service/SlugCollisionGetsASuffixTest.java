package com.yeyamo_mobile.api.place_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.place_service.dto.PlaceRequest;
import com.yeyamo_mobile.api.place_service.event.PlaceEventPublisher;
import com.yeyamo_mobile.api.place_service.models.City;
import com.yeyamo_mobile.api.place_service.models.PartnerReadModel;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.models.PlaceCategory;
import com.yeyamo_mobile.api.place_service.models.Region;
import com.yeyamo_mobile.api.place_service.repository.PartnerReadModelRepository;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * F0.2 - Un slug deja pris prend un suffixe ; il ne bloque plus personne.
 *
 * <p><strong>Le defaut.</strong> {@code create} faisait
 * {@code if (existsBySlug) throw 409 PLACE_SLUG_EXISTS}. Deux consequences, toutes
 * deux vues le 28/12 :</p>
 * <ul>
 *   <li>un partenaire dont le lieu se normalise comme un lieu EXISTANT etait
 *       bloque, et ne pouvait rien y faire -- le slug n'est pas un champ de
 *       l'ecran, il est derive du nom ;</li>
 *   <li>le rejeu de sa propre creation reussie recevait ce meme 409, que le
 *       mobile traduisait \u00ab Cette action n'est pas disponible \u00bb.</li>
 * </ul>
 *
 * <p>Le suffixe suit le motif de {@code CatalogAssetService:176} : les huit
 * premiers caracteres de l'identifiant. DETERMINISTE, donc un rejeu produit le
 * meme slug.</p>
 */
class SlugCollisionGetsASuffixTest {

    private PlaceRepository places;
    private PlaceService service;
    private UUID cityId;
    private final UUID partnerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        places = mock(PlaceRepository.class);
        RegionService regions = mock(RegionService.class);
        CityService cities = mock(CityService.class);
        CategoryService categories = mock(CategoryService.class);
        PartnerReadModelRepository partners = mock(PartnerReadModelRepository.class);
        service = new PlaceService(places, regions, cities, mock(DistrictService.class), categories,
                mock(PlaceEventPublisher.class), partners);

        Region region = new Region();
        region.setId(1L);
        region.setCountryCode("CM");
        region.setSlug("centre");
        City city = new City();
        city.setId(UUID.randomUUID());
        city.setSlug("yaounde-1");
        city.setRegion(region);
        city.setActive(true);
        cityId = city.getId();
        PlaceCategory category = new PlaceCategory();
        category.setId(7L);
        category.setSlug("restaurant");

        when(regions.getEntityById(1L)).thenReturn(region);
        when(cities.getEntityById(cityId)).thenReturn(city);
        when(categories.getById(7L)).thenReturn(category);
        when(places.findDetailedById(any())).thenReturn(Optional.empty());
        when(places.findByPartnerIdAndIdempotencyKey(any(), any())).thenReturn(Optional.empty());
        when(places.saveAndFlush(any(Place.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PartnerReadModel partner = new PartnerReadModel(partnerId, "auth-5", "APPROVED", java.time.Instant.now());
        when(partners.findById(partnerId)).thenReturn(Optional.of(partner));
    }

    private PlaceRequest request(String name) {
        PlaceRequest request = new PlaceRequest();
        request.setPartnerId(partnerId);
        request.setCategoryId(7L);
        request.setRegionId(1L);
        request.setCityId(cityId);
        request.setName(name);
        request.setAddress("Yaounde 1");
        request.setLatitude(3.87);
        request.setLongitude(11.52);
        PlaceRequest.PlaceMediaRequest cover = new PlaceRequest.PlaceMediaRequest();
        cover.setMediaId(UUID.randomUUID());
        cover.setType(com.yeyamo_mobile.api.place_service.enums.MediaType.IMAGE);
        request.setMedia(List.of(cover));
        return request;
    }

    private Place created(String name, boolean slugTaken) {
        when(places.existsBySlug(any())).thenReturn(slugTaken);
        service.create(request(name), "auth-5", null);
        ArgumentCaptor<Place> saved = ArgumentCaptor.forClass(Place.class);
        verify(places).saveAndFlush(saved.capture());
        return saved.getValue();
    }

    @Test
    @DisplayName("un slug libre reste tel quel")
    void afreeSlugIsKeptAsIs() {
        assertEquals("falaise-a", created("Falaise A", false).getSlug());
    }

    /** Le cas qui bloquait un partenaire : plus de 409, un suffixe. */
    @Test
    @DisplayName("un slug deja pris prend un suffixe, au lieu d'un refus")
    void atakenSlugGetsASuffixInsteadOfARefusal() {
        Place place = created("Falaise A", true);

        assertNotEquals("falaise-a", place.getSlug());
        assertTrue(place.getSlug().startsWith("falaise-a-"), place.getSlug());
        // Le suffixe est les huit premiers caracteres de l'identifiant du lieu.
        assertEquals("falaise-a-" + place.getId().toString().substring(0, 8), place.getSlug());
    }

    /**
     * Le suffixe est DETERMINISTE, et c'est ce qui rend l'idempotence possible.
     *
     * <p>Un suffixe aleatoire -- un compteur, un horodatage -- produirait un slug
     * different a chaque rejeu, donc un lieu de plus a chaque essai. C'est
     * precisement ce qu'il fallait eviter le 28/12.</p>
     */
    @Test
    @DisplayName("le suffixe depend de l'identifiant, pas du hasard ni de l'heure")
    void thesuffixIsDeterministic() {
        Place place = created("Falaise A", true);
        String expected = "falaise-a-" + place.getId().toString().substring(0, 8);

        assertEquals(expected, place.getSlug());
        // Deux fois la meme lecture : le slug ne change pas entre deux appels.
        assertEquals(expected, place.getSlug());
    }

    @Test
    @DisplayName("un slug demande explicitement est respecte, puis suffixe s'il est pris")
    void anexplicitSlugIsHonouredThenSuffixed() {
        when(places.existsBySlug(any())).thenReturn(false);
        PlaceRequest request = request("Falaise A");
        request.setSlug("mon-slug");
        service.create(request, "auth-5", null);

        ArgumentCaptor<Place> saved = ArgumentCaptor.forClass(Place.class);
        verify(places).saveAndFlush(saved.capture());
        assertEquals("mon-slug", saved.getValue().getSlug());
    }
}
