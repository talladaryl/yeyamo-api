package com.yeyamo_mobile.api.place_service.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.City;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.models.Region;
import com.yeyamo_mobile.api.place_service.repository.CityRepository;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;
import com.yeyamo_mobile.api.place_service.repository.RegionRepository;

/**
 * Le MEME defaut que catalog-service, cherche et trouve dans place-service.
 *
 * <p><strong>Ce qui ne allait pas.</strong>
 * {@code InternalPlaceSummaryController} chargeait un {@code Place} par
 * {@code findById} puis lisait {@code place.getCity().getName()}.
 * {@code Place.city} est {@code @ManyToOne(fetch = FetchType.LAZY)}
 * ({@code Place:66}) ; le controleur n'est pas transactionnel et place-service
 * tourne avec {@code spring.jpa.open-in-view=false}
 * ({@code cloud-conf-yeyamo/place-service.properties:14}). La lecture portait donc
 * sur un mandataire sans session, exactement comme {@code mediaIds} chez catalog
 * le 27/12. La garde {@code place.getCity() == null} ne protegeait rien : un
 * mandataire LAZY n'est jamais nul.</p>
 *
 * <p><strong>Qui appelle cette route.</strong> event-service
 * ({@code partner/PlaceSummaryClient:59}) et booking-service
 * ({@code infrastructure/client/PlaceSummaryClient:60}). Un lieu rattache a un
 * evenement passe par la.</p>
 *
 * <p><strong>Pourquoi H2 suffit ici, alors que catalog exigeait un vrai
 * PostgreSQL.</strong> {@code LazyInitializationException} vient de la SESSION
 * Hibernate, pas du moteur : le defaut se reproduit sur n'importe quelle base. Le
 * test de catalog avait besoin de PostGIS pour une autre raison -- son schema
 * declare {@code location geometry(Point,4326)}, que H2 ne sait pas creer.
 * {@code Place} n'a pas de colonne geometrique, donc le profil de test du depot
 * ({@code ddl-auto=create-drop} sur H2) convient. Ce test tourne donc dans la
 * verification Maven ordinaire, sans Docker.</p>
 *
 * <p>Ce qui compte pour le defaut est reproduit a l'identique :
 * {@code open-in-view=false}, un appel par HTTP, et aucune transaction autour du
 * controleur.</p>
 */
@SpringBootTest(properties = {
        "spring.jpa.open-in-view=false",
        "yeyamo.security.internal-token=test-internal-token"
})
@AutoConfigureMockMvc
class InternalPlaceSummaryDoesNotTouchLazyAssociationsTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private PlaceRepository places;
    @Autowired private CityRepository cities;
    @Autowired private RegionRepository regions;

    private UUID placeId;

    @BeforeEach
    void seed() {
        places.deleteAll();
        cities.deleteAll();
        regions.deleteAll();

        Region region = new Region();
        region.setName("Centre");
        region.setSlug("centre-" + UUID.randomUUID());
        region.setCode(Integer.toHexString(UUID.randomUUID().hashCode()).substring(0, 6));
        region.setCountryCode("CM");
        Region savedRegion = regions.save(region);

        City city = new City();
        city.setRegion(savedRegion);
        city.setName("Yaounde");
        city.setSlug("yaounde-" + UUID.randomUUID());
        City savedCity = cities.save(city);

        Place place = new Place();
        /*
         * G0.1. L'identifiant est pose, comme le font les deux chemins de
         * creation de production. Ce montage s'appuyait sur
         * `@GeneratedValue(strategy = UUID)` -- une annotation qui contredisait
         * le schema, puisque `places.id` n'a PAS de valeur par defaut en base.
         * Elle est retiree ; le montage pose donc l'identifiant lui-meme.
         */
        place.setId(UUID.randomUUID());
        place.setName("Hotel Mont Febe");
        place.setSlug("hotel-mont-febe-" + UUID.randomUUID());
        place.setRegion(savedRegion);
        place.setCity(savedCity);
        place.setLatitude(3.89);
        place.setLongitude(11.49);
        place.setCountryCode("CM");
        place.setStatus(PlaceStatus.PUBLISHED);
        placeId = places.save(place).getId();
    }

    /**
     * LE TEST QUI AURAIT DU ATTRAPER LE DEFAUT.
     *
     * <p>Avec l'ancien code, l'appel leve
     * {@code LazyInitializationException: could not initialize proxy [City#...] -
     * no Session}. Avec la projection, il rend le nom de la ville.</p>
     */
    @Test
    @DisplayName("Le résumé interne rend la ville sans session ouverte")
    void theSummaryAnswersTheCityWithoutAnOpenSession() throws Exception {
        String body = mockMvc.perform(get("/internal/places/" + placeId + "/summary")
                        .header("X-Internal-Token", "test-internal-token"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertTrue(body.contains("Yaounde"),
                "la reponse doit porter le nom de la ville, recu : " + body);
        assertTrue(body.contains("Hotel Mont Febe"),
                "la reponse doit porter le nom du lieu, recu : " + body);
        assertTrue(body.contains("PUBLISHED"),
                "la reponse doit porter le statut, recu : " + body);
    }

    /**
     * Un lieu inconnu ne rend aucune donnee.
     *
     * <p>L'assertion porte sur ce qui est vrai dans les deux cas : la reponse n'est
     * pas un succes et ne porte aucun champ de lieu. Elle ne fige PAS le code
     * exact, parce que le code exact est aujourd'hui faux et que le corriger
     * depasse ce correctif : {@code GlobalExceptionHandler:53} declare
     * {@code @ExceptionHandler(Exception.class)}, qui intercepte aussi le
     * {@code ResponseStatusException(NOT_FOUND)} du controleur et le rend en 500.
     * Ce defaut est anterieur a ce lot et touche TOUTES les routes de
     * place-service, donc il est signale, pas modifie ici.</p>
     */
    @Test
    @DisplayName("Un lieu inconnu ne rend aucune donnée")
    void anUnknownPlaceAnswersNothing() throws Exception {
        var response = mockMvc.perform(get("/internal/places/" + UUID.randomUUID() + "/summary")
                        .header("X-Internal-Token", "test-internal-token"))
                .andReturn()
                .getResponse();

        assertTrue(response.getStatus() >= 400,
                "un lieu inconnu ne doit pas repondre en succes, recu : " + response.getStatus());
        assertFalse(response.getContentAsString().contains("Yaounde"),
                "aucune donnee de lieu ne doit fuiter, recu : " + response.getContentAsString());
    }

    /**
     * Sans jeton interne, la route reste fermee : le filtre partage prend le
     * relais. La correction ne devait pas ouvrir la porte au passage.
     */
    @Test
    @DisplayName("Sans jeton interne, la route refuse")
    void withoutATokenTheRouteStaysClosed() throws Exception {
        int status = mockMvc.perform(get("/internal/places/" + placeId + "/summary"))
                .andReturn()
                .getResponse()
                .getStatus();

        assertEquals(401, status, "la route interne doit refuser sans X-Internal-Token");
    }
}
