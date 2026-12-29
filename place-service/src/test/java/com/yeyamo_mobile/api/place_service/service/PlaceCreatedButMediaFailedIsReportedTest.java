package com.yeyamo_mobile.api.place_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.yeyamo_mobile.api.place_service.dto.PlaceRequest;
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
 * F0.2 - Un lieu n'est JAMAIS cree sans ses photos.
 *
 * <p><strong>L'hypothese de la consigne, et ce que le code dit.</strong> La
 * consigne cherchait l'erreur dans « l'etape qui suit la creation : rattachement
 * des medias, {@code PATCH /places/{id}/media}, publication, resume interne ».
 * <strong>Il n'y a pas d'etape suivante.</strong>
 * {@code add-place-step4.tsx:58-80} fait UN SEUL appel, les medias dans le corps ;
 * cote serveur, {@code applyRequest} appelle {@code applyMedia} AVANT
 * {@code saveAndFlush}, dans la meme transaction. Un media refuse fait donc
 * echouer la creation entiere -- le lieu n'existe pas -- et un media accepte est
 * ecrit avec lui.</p>
 *
 * <p><strong>Consequence : le message « Le lieu a ete cree, mais ses photos n'ont
 * pas pu etre ajoutees » n'a aucun declencheur sur ce chemin.</strong> Plutot que
 * d'inventer un cas qui n'existe pas, ce test cloue l'invariant qui le rend
 * inutile. Si quelqu'un deplace un jour le rattachement APRES l'ecriture, c'est
 * ici que cela se verra.</p>
 *
 * <p>La vraie cause de « Creation impossible » pour un lieu cree etait ailleurs :
 * le delai client de 15 s ({@code client.ts:237}) expirait avant un serveur qui
 * mettait 19 s. C'est traite par {@code PlaceCreationIsIdempotentTest} et par la
 * reprise cote mobile.</p>
 */
class PlaceCreatedButMediaFailedIsReportedTest {

    private PlaceRepository places;
    private PlaceEventPublisher publisher;
    private PlaceService service;
    private UUID cityId;
    private final UUID partnerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        places = mock(PlaceRepository.class);
        RegionService regions = mock(RegionService.class);
        CityService cities = mock(CityService.class);
        CategoryService categories = mock(CategoryService.class);
        publisher = mock(PlaceEventPublisher.class);
        PartnerReadModelRepository partners = mock(PartnerReadModelRepository.class);
        service = new PlaceService(places, regions, cities, mock(DistrictService.class), categories,
                publisher, partners);

        Region region = new Region();
        region.setId(1L);
        region.setCountryCode("CM");
        City city = new City();
        city.setId(UUID.randomUUID());
        city.setRegion(region);
        city.setActive(true);
        cityId = city.getId();
        PlaceCategory category = new PlaceCategory();
        category.setId(7L);

        when(regions.getEntityById(1L)).thenReturn(region);
        when(cities.getEntityById(cityId)).thenReturn(city);
        when(categories.getById(7L)).thenReturn(category);
        when(places.existsBySlug(any())).thenReturn(false);
        when(places.findDetailedById(any())).thenReturn(Optional.empty());
        when(places.findByPartnerIdAndIdempotencyKey(any(), any())).thenReturn(Optional.empty());
        when(places.saveAndFlush(any(Place.class))).thenAnswer(call -> call.getArgument(0));

        PartnerReadModel partner = new PartnerReadModel(partnerId, "auth-5", "APPROVED", java.time.Instant.now());
        when(partners.findById(partnerId)).thenReturn(Optional.of(partner));
    }

    private PlaceRequest request(boolean withMedia) {
        PlaceRequest request = new PlaceRequest();
        request.setPartnerId(partnerId);
        request.setCategoryId(7L);
        request.setRegionId(1L);
        request.setCityId(cityId);
        request.setName("Falaise A");
        request.setAddress("Yaounde 1");
        request.setLatitude(3.87);
        request.setLongitude(11.52);
        if (withMedia) {
            PlaceRequest.PlaceMediaRequest cover = new PlaceRequest.PlaceMediaRequest();
            cover.setMediaId(UUID.randomUUID());
            cover.setType(com.yeyamo_mobile.api.place_service.enums.MediaType.IMAGE);
            request.setMedia(List.of(cover));
        }
        return request;
    }

    /**
     * Sans photo, le lieu n'est pas cree du tout.
     *
     * <p>C'est la regle de P2 a. Elle garantit qu'il ne peut pas exister de lieu
     * publie par un partenaire sans couverture -- donc pas de \u00ab cree mais sans
     * photos \u00bb.</p>
     */
    @Test
    @DisplayName("sans photo, aucun lieu n'est ecrit")
    void withoutAPhotoNoPlaceIsWritten() {
        ApiException refused = assertThrows(ApiException.class,
                () -> service.create(request(false), "auth-5", null));

        assertEquals("PLACE_COVER_REQUIRED", refused.getCode());
        assertEquals(HttpStatus.BAD_REQUEST, refused.getStatus());
        verify(places, never()).saveAndFlush(any(Place.class));
        verify(publisher, never()).publishCreated(any());
    }

    /**
     * L'invariant qui rend le message inutile, lu dans la source.
     *
     * <p>{@code applyMedia} doit etre appelee AVANT {@code saveAndFlush}. Si
     * l'ordre s'inversait, un lieu pourrait exister pendant qu'un media est
     * refuse -- et il faudrait alors le message de la consigne.</p>
     */
    @Test
    @DisplayName("les medias sont rattaches AVANT l'ecriture, dans la meme transaction")
    void mediaIsAttachedBeforeTheWrite() throws java.io.IOException {
        Path source = Path.of("src", "main", "java", "com", "yeyamo_mobile", "api",
                "place_service", "service", "PlaceService.java");
        String code = Files.readString(source, StandardCharsets.UTF_8);

        int applyRequest = code.indexOf("applyRequest(place, request, actorId);");
        int write = code.indexOf("placeRepository.saveAndFlush(place)");
        assertTrue(applyRequest > 0 && write > applyRequest,
                "le rattachement des medias doit preceder l'ecriture : "
                        + "sinon un lieu peut exister sans ses photos");

        // Et la creation est transactionnelle : une exception annule l'ecriture.
        assertTrue(code.contains("@Transactional"),
                "sans transaction, une erreur apres l'ecriture laisserait un lieu orphelin");
    }

    /**
     * Et l'evenement de creation part APRES l'ecriture, pas avant.
     *
     * <p>Dans l'autre ordre, un consommateur pourrait recevoir la creation d'un
     * lieu que la transaction finirait par annuler.</p>
     */
    @Test
    @DisplayName("l'evenement de creation part apres l'ecriture")
    void theCreatedEventIsPublishedAfterTheWrite() {
        service.create(request(true), "auth-5", null);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(places, publisher);
        order.verify(places).saveAndFlush(any(Place.class));
        order.verify(publisher).publishCreated(any());
    }
}
