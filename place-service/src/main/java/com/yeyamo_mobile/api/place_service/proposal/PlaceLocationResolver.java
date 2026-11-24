package com.yeyamo_mobile.api.place_service.proposal;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.place_service.models.City;
import com.yeyamo_mobile.api.place_service.models.Region;
import com.yeyamo_mobile.api.place_service.repository.CityRepository;
import com.yeyamo_mobile.api.place_service.repository.RegionRepository;

/**
 * À quelle ville rattacher un lieu proposé depuis un événement.
 *
 * <p>Un lieu de YeYamo <strong>doit</strong> avoir une région et une ville :
 * {@code places.region_id} et {@code places.city_id_uuid} sont {@code NOT NULL}. Le
 * partenaire, lui, ne donne qu'un nom de ville et un point sur la carte — jamais un
 * identifiant. C'est donc ici que la ville est reconnue, et nulle part dans le
 * client.</p>
 *
 * <p>Deux voies, dans cet ordre : le <strong>nom</strong> de la ville saisie, comparé
 * sans accents ni casse ({@link PlaceMatching#normalise}), puis la ville
 * <strong>la plus proche</strong> du point parmi celles du pays. La seconde voie
 * tranche quand le partenaire écrit « Douala 5e » ou laisse le champ vide.</p>
 */
@Component
public class PlaceLocationResolver {

    private final RegionRepository regions;
    private final CityRepository cities;

    public PlaceLocationResolver(RegionRepository regions, CityRepository cities) {
        this.regions = regions;
        this.cities = cities;
    }

    /**
     * La ville à laquelle rattacher le lieu, région comprise ({@link City#getRegion()}).
     *
     * @return vide quand le pays n'a aucune ville active : aucun lieu n'est alors
     *     créé, plutôt qu'un enregistrement incomplet qui échouerait à l'insertion.
     */
    public Optional<City> resolve(String countryCode, String cityName, Double latitude, Double longitude) {
        List<City> candidates = activeCities(countryCode);
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        String wanted = PlaceMatching.normalise(cityName);
        if (!wanted.isEmpty()) {
            Optional<City> byName = candidates.stream()
                    .filter(city -> PlaceMatching.normalise(city.getName()).equals(wanted))
                    .findFirst();
            if (byName.isPresent()) {
                return byName;
            }
        }
        if (latitude == null || longitude == null) {
            return Optional.of(candidates.get(0));
        }
        return candidates.stream()
                .filter(city -> city.getLatitude() != null && city.getLongitude() != null)
                .min((left, right) -> Double.compare(
                        PlaceMatching.distanceMetres(latitude, longitude, left.getLatitude(), left.getLongitude()),
                        PlaceMatching.distanceMetres(latitude, longitude, right.getLatitude(), right.getLongitude())))
                .or(() -> Optional.of(candidates.get(0)));
    }

    /**
     * Les villes actives du pays. Sans code pays, toutes les villes actives : mieux
     * vaut la ville la plus proche qu'aucun lieu.
     */
    private List<City> activeCities(String countryCode) {
        List<Region> scope = countryCode == null || countryCode.isBlank()
                ? regions.findAll()
                : regions.findByCountryCodeAndActiveTrueOrderByNameAsc(countryCode.trim().toUpperCase());
        List<City> candidates = new ArrayList<>();
        for (Region region : scope) {
            cities.findByRegionId(region.getId()).stream().filter(City::isActive).forEach(candidates::add);
        }
        return candidates;
    }
}
