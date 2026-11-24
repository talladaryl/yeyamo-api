package com.yeyamo_mobile.api.place_service.proposal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.place_service.models.City;
import com.yeyamo_mobile.api.place_service.models.Region;
import com.yeyamo_mobile.api.place_service.repository.CityRepository;
import com.yeyamo_mobile.api.place_service.repository.RegionRepository;

/**
 * Un partenaire donne un nom de ville et un point sur la carte. La base, elle, exige
 * une région et une ville connues : c'est ici que l'une devient l'autre.
 */
class PlaceLocationResolverTests {

    private static final double DOUALA_LAT = 4.0469;
    private static final double DOUALA_LNG = 9.6966;
    private static final double YAOUNDE_LAT = 3.8480;
    private static final double YAOUNDE_LNG = 11.5021;

    private final RegionRepository regions = mock(RegionRepository.class);
    private final CityRepository cities = mock(CityRepository.class);
    private final PlaceLocationResolver resolver = new PlaceLocationResolver(regions, cities);

    private Region littoral;
    private Region centre;
    private City douala;
    private City yaounde;

    @BeforeEach
    void setUp() {
        littoral = region(1L, "Littoral");
        centre = region(2L, "Centre");
        douala = city(littoral, "Douala", DOUALA_LAT, DOUALA_LNG);
        yaounde = city(centre, "Yaoundé", YAOUNDE_LAT, YAOUNDE_LNG);
        when(regions.findByCountryCodeAndActiveTrueOrderByNameAsc("CM")).thenReturn(List.of(centre, littoral));
        when(cities.findByRegionId(1L)).thenReturn(List.of(douala));
        when(cities.findByRegionId(2L)).thenReturn(List.of(yaounde));
    }

    @Test
    @DisplayName("Le nom de la ville saisie est reconnu, sans accents ni casse")
    void cityNameIsRecognised() {
        assertThat(resolver.resolve("CM", "yaounde", DOUALA_LAT, DOUALA_LNG)).contains(yaounde);
        assertThat(resolver.resolve("cm", "DOUALA", null, null)).contains(douala);
    }

    @Test
    @DisplayName("Un nom inconnu retombe sur la ville la plus proche du point")
    void unknownNameFallsBackToTheNearestCity() {
        // « Douala 5e » n'est pas une ville du referentiel : le point tranche.
        assertThat(resolver.resolve("CM", "Douala 5e", DOUALA_LAT + 0.01, DOUALA_LNG)).contains(douala);
        assertThat(resolver.resolve("CM", "", YAOUNDE_LAT, YAOUNDE_LNG + 0.02)).contains(yaounde);
    }

    @Test
    @DisplayName("Sans coordonnées ni nom reconnu, la première ville du pays sert")
    void withoutCoordinatesTheFirstCityServes() {
        assertThat(resolver.resolve("CM", null, null, null)).isPresent();
    }

    @Test
    @DisplayName("Une ville désactivée n'est jamais choisie")
    void inactiveCitiesAreNeverChosen() {
        douala.setActive(false);

        assertThat(resolver.resolve("CM", "Douala", DOUALA_LAT, DOUALA_LNG)).contains(yaounde);
    }

    @Test
    @DisplayName("Un pays sans aucune ville ne rend rien : aucun lieu ne sera créé")
    void countryWithoutCitiesResolvesToNothing() {
        when(regions.findByCountryCodeAndActiveTrueOrderByNameAsc("GA")).thenReturn(List.of());

        assertThat(resolver.resolve("GA", "Libreville", 0.39, 9.45)).isEmpty();
    }

    private static Region region(Long id, String name) {
        Region region = new Region();
        region.setId(id);
        region.setName(name);
        region.setCountryCode("CM");
        return region;
    }

    private static City city(Region region, String name, double latitude, double longitude) {
        City city = new City();
        city.setId(UUID.randomUUID());
        city.setName(name);
        city.setRegion(region);
        city.setLatitude(latitude);
        city.setLongitude(longitude);
        city.setActive(true);
        return city;
    }
}
