package com.yeyamo_mobile.api.place_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.place_service.dto.PlaceRequest;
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
 * T2-B 1.2. Un etablissement cree par un partenaire APPROUVE est PUBLIE.
 *
 * <p><strong>Le defaut mesure.</strong> L'application envoyait
 * {@code status: 'DRAFT'} en dur, et son type n'autorisait meme pas
 * {@code PUBLISHED}. Le lieu restait brouillon : invisible des listes publiques
 * qui filtrent toutes sur {@code PUBLISHED}, jamais active dans l'index de
 * decouverte, et absent de la file de validation de la console qui regarde
 * {@code PENDING}. D'ou « enregistre en brouillon, en attente de validation »
 * suivi de rien du tout, nulle part.</p>
 *
 * <p><strong>Ces tests echouaient avant la correction</strong> : le statut
 * demande par le client etait applique tel quel.</p>
 */
class PartnerEstablishmentIsPublishedTest {
    private PlaceRepository places;
    private RegionService regions;
    private CityService cities;
    private CategoryService categories;
    private PlaceEventPublisher publisher;
    private PartnerReadModelRepository partners;
    private PlaceService service;

    private Region region;
    private City city;
    private final UUID partnerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        places = mock(PlaceRepository.class);
        regions = mock(RegionService.class);
        cities = mock(CityService.class);
        categories = mock(CategoryService.class);
        publisher = mock(PlaceEventPublisher.class);
        partners = mock(PartnerReadModelRepository.class);
        service = new PlaceService(places, regions, cities, mock(DistrictService.class), categories, publisher, partners);

        region = new Region();
        region.setId(1L);
        region.setName("Littoral");
        region.setSlug("littoral");
        region.setCountryCode("CM");
        city = new City();
        city.setId(UUID.randomUUID());
        city.setName("Douala");
        city.setSlug("douala");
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
        // F0.2 : `create` passe par `saveAndFlush`, pour que la violation
        // d'unicite concurrente survienne DANS le bloc qui la rattrape et non a
        // la fermeture de la transaction. Les deux sont stubes : d'autres
        // chemins de ce service appellent encore `save`.
        when(places.saveAndFlush(any(Place.class))).thenAnswer(invocation -> {
            Place saved = invocation.getArgument(0);
            if (saved.getId() == null) saved.setId(UUID.randomUUID());
            return saved;
        });
        when(places.save(any(Place.class))).thenAnswer(invocation -> {
            Place saved = invocation.getArgument(0);
            if (saved.getId() == null) saved.setId(UUID.randomUUID());
            return saved;
        });
        when(places.findDetailedById(any())).thenReturn(Optional.empty());
    }

    /**
     * La requete d'un partenaire, COUVERTURE COMPRISE depuis P2 a.
     *
     * <p>Ces scenarios parlent du STATUT, pas des photos ; la couverture n'est ici
     * qu'une precondition de la publication, au meme titre que la region ou les
     * coordonnees. Elle a ete ajoutee parce que P2 a en fait une regle serveur, et
     * non parce que la regle de statut aurait change -- celle de T2-B 1.2 est
     * inchangee, et c'est bien ce que ces tests continuent de prouver.</p>
     */
    private PlaceRequest request(PlaceStatus requested) {
        PlaceRequest request = new PlaceRequest();
        request.setPartnerId(partnerId);
        request.setCategoryId(7L);
        request.setRegionId(1L);
        request.setCityId(city.getId());
        request.setName("Chez Nkolo");
        request.setLatitude(4.05);
        request.setLongitude(9.70);
        request.setCountryCode("CM");
        request.setStatus(requested);
        request.setMedia(java.util.List.of(cover()));
        return request;
    }

    /** Une photo de couverture, telle que l'etape « Photos » l'envoie (P2 a). */
    private static PlaceRequest.PlaceMediaRequest cover() {
        PlaceRequest.PlaceMediaRequest media = new PlaceRequest.PlaceMediaRequest();
        media.setMediaId(UUID.fromString("7b4f5c0e-1d2a-4b3c-8d9e-0f1a2b3c4d5e"));
        media.setType(com.yeyamo_mobile.api.place_service.enums.MediaType.IMAGE);
        return media;
    }

    /**
     * P2 a - Un partenaire ne publie pas un etablissement sans photo.
     *
     * <p>L'ecran desactive « Publier » sans couverture, mais un ecran n'est pas une
     * regle : la route reste appelable directement. Ce test est la raison pour
     * laquelle la requete ci-dessus porte desormais une photo.</p>
     */
    @Test
    @DisplayName("un partenaire approuvé sans photo est refusé, et rien n'est écrit")
    void anApprovedPartnerWithoutAPhotoIsRefusedAndNothingIsWritten() {
        partnerIs("APPROVED");
        PlaceRequest withoutCover = request(PlaceStatus.DRAFT);
        withoutCover.setMedia(java.util.List.of());

        ApiException refused = assertThrows(ApiException.class, () -> service.create(withoutCover, "5"));

        assertEquals("PLACE_COVER_REQUIRED", refused.getCode());
        verify(places, never()).save(any());
        verify(places, never()).saveAndFlush(any());
        verify(publisher, never()).publishCreated(any());
    }

    /** Une galerie ABSENTE est refusee comme une galerie vide : le lieu serait publie sans image. */
    @Test
    @DisplayName("une galerie absente est refusée comme une galerie vide")
    void anabsentGalleryIsRefusedLikeAnEmptyOne() {
        partnerIs("APPROVED");
        PlaceRequest withoutMedia = request(PlaceStatus.DRAFT);
        withoutMedia.setMedia(null);

        assertThrows(ApiException.class, () -> service.create(withoutMedia, "5"));

        verify(places, never()).save(any());
        verify(places, never()).saveAndFlush(any());
    }

    private void partnerIs(String status) {
        when(partners.findById(partnerId))
                .thenReturn(Optional.of(new PartnerReadModel(partnerId, "5", status, Instant.now())));
    }

    @Test
    @DisplayName("un partenaire approuvé publie, même si l'application demande un brouillon")
    void anApprovedPartnerPublishesEvenWhenTheClientAsksForADraft() {
        partnerIs("APPROVED");

        service.create(request(PlaceStatus.DRAFT), "5");

        org.mockito.ArgumentCaptor<Place> saved = org.mockito.ArgumentCaptor.forClass(Place.class);
        verify(places).saveAndFlush(saved.capture());
        assertEquals(PlaceStatus.PUBLISHED, saved.getValue().getStatus(),
                "le statut demandé par le client est ignoré sur ce chemin");
        assertTrue(saved.getValue().isClaimed(), "l'établissement appartient à son partenaire");
        verify(publisher).publishCreated(saved.getValue());
    }

    @Test
    @DisplayName("un statut absent donne le même résultat : publié")
    void anAbsentStatusAlsoPublishes() {
        partnerIs("APPROVED");

        service.create(request(null), "5");

        org.mockito.ArgumentCaptor<Place> saved = org.mockito.ArgumentCaptor.forClass(Place.class);
        verify(places).saveAndFlush(saved.capture());
        assertEquals(PlaceStatus.PUBLISHED, saved.getValue().getStatus());
    }

    @Test
    @DisplayName("un partenaire NON approuvé est refusé avant toute écriture")
    void anUnapprovedPartnerIsRefusedBeforeAnyWrite() {
        partnerIs("SUBMITTED");

        ApiException refused = assertThrows(ApiException.class, () -> service.create(request(null), "5"));

        assertEquals("PARTNER_NOT_APPROVED", refused.getCode());
        verify(places, never()).save(any(Place.class));
        verify(places, never()).saveAndFlush(any(Place.class));
        verify(publisher, never()).publishCreated(any());
    }

    @Test
    @DisplayName("le partenaire d'un autre compte est refusé")
    void someoneElsesPartnerIsRefused() {
        partnerIs("APPROVED");

        ApiException refused = assertThrows(ApiException.class, () -> service.create(request(null), "57"));

        assertEquals("PARTNER_FORBIDDEN", refused.getCode());
        verify(places, never()).save(any(Place.class));
        verify(places, never()).saveAndFlush(any(Place.class));
    }

    @Test
    @DisplayName("la route d'administration continue d'honorer le statut demandé")
    void theAdministrationRouteStillHonoursTheRequestedStatus() {
        // Sans acteur : c'est `AdminPlaceController`, réservé à ADMIN et SUPER_ADMIN.
        service.create(request(PlaceStatus.DRAFT));

        org.mockito.ArgumentCaptor<Place> saved = org.mockito.ArgumentCaptor.forClass(Place.class);
        verify(places).saveAndFlush(saved.capture());
        assertEquals(PlaceStatus.DRAFT, saved.getValue().getStatus(),
                "l'administration garde la main sur le statut");
    }
}
