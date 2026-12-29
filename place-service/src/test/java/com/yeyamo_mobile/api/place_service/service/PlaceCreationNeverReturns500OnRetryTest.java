package com.yeyamo_mobile.api.place_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

import com.yeyamo_mobile.api.place_service.dto.PlaceRequest;
import com.yeyamo_mobile.api.place_service.dto.PlaceResponse;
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
 * F0.2 - Un rejeu concurrent ne rend JAMAIS 500.
 *
 * <p><strong>Le 500 du 28/12 a 12:03:56.</strong> Le second essai est parti
 * pendant que le premier finissait d'ecrire. La porte de la cle de tentative LIT,
 * elle ne verrouille pas : les deux l'ont donc franchie. C'est ensuite l'index
 * unique qui a tranche, au `flush`, et la
 * {@code DataIntegrityViolationException} est remontee en
 * {@code 500 INTERNAL_ERROR}.</p>
 *
 * <p><strong>Pourquoi le perdant ne doit pas rendre 500.</strong> Du point de vue
 * de la personne, son lieu EXISTE -- l'autre essai vient de le creer. Un 500 lui
 * dit « une erreur serveur est survenue », ce qui est faux et la pousse a
 * reessayer, donc a repartir pour un tour.</p>
 *
 * <p>Le `flush` est explicite pour cette raison : sans lui, la violation
 * surviendrait a la fermeture de la transaction, hors du bloc qui la rattrape.</p>
 */
class PlaceCreationNeverReturns500OnRetryTest {

    private PlaceRepository places;
    private PlaceService service;
    private UUID cityId;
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
        PartnerReadModelRepository partners = mock(PartnerReadModelRepository.class);
        service = new PlaceService(places, regions, cities, mock(DistrictService.class), categories,
                mock(PlaceEventPublisher.class), partners);

        region = new Region();
        region.setId(1L);
        region.setCountryCode("CM");
        city = new City();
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

        PartnerReadModel partner = new PartnerReadModel(partnerId, "auth-5", "APPROVED", java.time.Instant.now());
        when(partners.findById(partnerId)).thenReturn(Optional.of(partner));
    }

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
        request.setMedia(List.of(cover));
        return request;
    }

    /**
     * Le scenario exact du 28/12 a 12:03:56.
     *
     * <p>La premiere lecture de la cle ne trouve rien -- l'autre essai n'a pas
     * encore ecrit --, l'ecriture viole l'index, et la SECONDE lecture trouve le
     * lieu que l'autre vient de creer.</p>
     */
    @Test
    @DisplayName("une violation d'unicite concurrente rend le lieu, pas une 500")
    void aconcurrentUniqueViolationReturnsThePlace() {
        Place winner = new Place();
        winner.setId(UUID.randomUUID());
        winner.setName("Falaise A");
        winner.setPartnerId(partnerId);
        // PlaceResponse lit la geographie : un lieu sans region ne se projette pas.
        winner.setRegion(region);
        winner.setCity(city);
        winner.setIdempotencyKey(KEY);

        when(places.findByPartnerIdAndIdempotencyKey(partnerId, KEY))
                .thenReturn(Optional.empty())   // premiere lecture : l'autre n'a pas fini
                .thenReturn(Optional.of(winner)); // apres la violation : il a fini
        when(places.saveAndFlush(any(Place.class)))
                .thenThrow(new DataIntegrityViolationException("uk_place_partner_idempotency"));

        PlaceResponse response = service.create(request(), "auth-5", KEY);

        assertNotNull(response, "le perdant de la course doit rendre le lieu du gagnant");
        assertEquals(winner.getId(), response.id());
    }

    /**
     * Sans cle, on ne peut pas savoir lequel est le notre -- mais pas de 500 non plus.
     *
     * <p>Le refus reste, parce qu'il n'y a rien a rendre, mais il porte un code
     * applicatif que le mobile sait traduire, et un 409 plutot qu'un 500 : ce n'est
     * pas une panne du serveur, c'est un conflit.</p>
     */
    @Test
    @DisplayName("sans cle, le conflit est un 409 lisible, jamais un 500")
    void withoutAKeyTheConflictIsAReadable409() {
        when(places.saveAndFlush(any(Place.class)))
                .thenThrow(new DataIntegrityViolationException("places_slug_key"));

        ApiException refused = assertThrows(ApiException.class,
                () -> service.create(request(), "auth-5", null));

        assertEquals(HttpStatus.CONFLICT, refused.getStatus());
        assertEquals("PLACE_ALREADY_EXISTS", refused.getCode());
        assertTrue(refused.getMessage().contains("vient d'etre cree"), refused.getMessage());
        // Et surtout : pas de 500.
        assertEquals(409, refused.getStatus().value());
    }

    /**
     * PLACE_SLUG_EXISTS n'existe plus sur le chemin de CREATION.
     *
     * <p>Les trois 409 du 28/12 (12:04:04, 12:04:09, 12:04:16) portaient ce code,
     * que le mobile rendait \u00ab Cette action n'est pas disponible \u00bb. Lu dans la
     * source, parce qu'un `throw` oublie ne se voit pas autrement.</p>
     *
     * <p><strong>Pourquoi le corps de la methode et non le fichier.</strong> Une
     * premiere version de ce test balayait TOUT PlaceService : elle echouait a cause
     * d'une occurrence legitime, sur le chemin de MISE A JOUR, ou un partenaire qui
     * renomme son lieu vers un nom deja pris doit bien etre refuse -- lui ajouter un
     * suffixe changerait son adresse publique a son insu. Le code y est desormais
     * traduit en francais ; seule la CREATION ne doit plus le lever.</p>
     */
    @Test
    @DisplayName("la creation ne peut plus lever PLACE_SLUG_EXISTS")
    void creationCanNoLongerThrowSlugExists() throws java.io.IOException {
        java.nio.file.Path source = java.nio.file.Path.of("src", "main", "java", "com",
                "yeyamo_mobile", "api", "place_service", "service", "PlaceService.java");
        String whole = java.nio.file.Files.readString(source, java.nio.charset.StandardCharsets.UTF_8);

        String body = methodBody(whole,
                "public PlaceResponse create(PlaceRequest request, String actorId, String idempotencyKey)");
        assertFalse(body.isBlank(), "la signature de create a change : ce test ne lit plus rien");

        String code = body.lines()
                .filter(line -> !line.strip().startsWith("*") && !line.strip().startsWith("//"))
                .reduce("", (left, right) -> left + "\n" + right);

        assertTrue(code.indexOf("new ApiException(\"PLACE_SLUG_EXISTS\"") < 0,
                "PLACE_SLUG_EXISTS est revenu dans create : un partenaire peut de nouveau etre bloque");
    }

    /**
     * Le corps d'une methode, delimite en comptant les accolades.
     *
     * <p>Decouper a la signature suivante ne marcherait pas : les commentaires de
     * documentation contiennent des accolades {@code @code}. On part de la premiere
     * accolade ouvrante apres la signature et on s'arrete a celle qui la ferme.</p>
     */
    private static String methodBody(String source, String signature) {
        int at = source.indexOf(signature);
        if (at < 0) {
            return "";
        }
        int open = source.indexOf('{', at);
        if (open < 0) {
            return "";
        }
        int depth = 0;
        for (int index = open; index < source.length(); index++) {
            char letter = source.charAt(index);
            if (letter == '{') {
                depth++;
            } else if (letter == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(open, index + 1);
                }
            }
        }
        return "";
    }
}
