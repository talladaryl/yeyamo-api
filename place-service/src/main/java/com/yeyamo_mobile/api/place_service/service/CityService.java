package com.yeyamo_mobile.api.place_service.service;

import java.util.UUID;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.place_service.dto.CityRequest;
import com.yeyamo_mobile.api.place_service.dto.CityResponse;
import com.yeyamo_mobile.api.place_service.exception.ApiException;
import com.yeyamo_mobile.api.place_service.models.City;
import com.yeyamo_mobile.api.place_service.models.Region;
import com.yeyamo_mobile.api.place_service.repository.CityRepository;
import com.yeyamo_mobile.api.place_service.util.SlugUtil;

@Service
@Transactional
public class CityService {

    private final CityRepository cityRepository;
    private final RegionService regionService;
    private final com.yeyamo_mobile.api.place_service.repository.DistrictRepository districtRepository;
    private final com.yeyamo_mobile.api.place_service.repository.PlaceRepository placeRepository;

    public CityService(CityRepository cityRepository, RegionService regionService,com.yeyamo_mobile.api.place_service.repository.DistrictRepository districtRepository,com.yeyamo_mobile.api.place_service.repository.PlaceRepository placeRepository) {
        this.cityRepository = cityRepository;
        this.regionService = regionService;
        this.districtRepository=districtRepository;this.placeRepository=placeRepository;
    }
    public CityResponse setActive(UUID id,boolean active){City city=getEntityById(id);city.setActive(active);return CityResponse.from(cityRepository.save(city));}
    public void delete(UUID id){City city=getEntityById(id);if(districtRepository.existsByCityId(id)||placeRepository.existsByCityId(id))throw new ApiException("CITY_IN_USE","La ville est referencee et ne peut pas etre supprimee",HttpStatus.CONFLICT);cityRepository.delete(city);}

    @Transactional(readOnly = true)
    public List<CityResponse> listByRegion(Long regionId) {
        return cityRepository.findByRegionId(regionId).stream().map(CityResponse::from).toList();
    }

    /**
     * Toutes les villes actives, regions confondues (CP 5.2).
     *
     * <p>L'ecran de localisation d'un lieu en a besoin pour PREREMPLIR la region
     * et la ville a partir de l'adresse choisie : il doit chercher dans tout le
     * referentiel, pas dans une region deja connue -- c'est justement la region
     * qu'il cherche. Sans cette route, il lui faudrait dix appels
     * {@code /cities/region/{id}} pour la meme information.</p>
     *
     * <p>Lecture seule et publique, comme les autres routes du referentiel. Les
     * villes inactives sont ecartees ici : l'appelant n'a pas a refaire ce tri,
     * et une ville retiree ne doit plus etre proposee.</p>
     */
    @Transactional(readOnly = true)
    public List<CityResponse> listActiveCities() {
        return cityRepository.findAll().stream()
                .filter(City::isActive)
                .map(CityResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public City getEntityById(UUID id) {
        return cityRepository.findById(id)
                .orElseThrow(() -> new ApiException("CITY_NOT_FOUND", "Ville introuvable", HttpStatus.NOT_FOUND));
    }

    public CityResponse create(CityRequest request) {
        Region region = regionService.getEntityById(request.getRegionId());
        String slug = resolveSlug(request.getSlug(), request.getName());
        if (cityRepository.existsByRegionIdAndSlug(region.getId(), slug)) {
            throw new ApiException("CITY_SLUG_EXISTS", "Ce slug de ville existe deja dans cette region", HttpStatus.CONFLICT);
        }

        City city = new City();
        city.setRegion(region);
        city.setName(request.getName());
        city.setSlug(slug);
        city.setLatitude(request.getLatitude());
        city.setLongitude(request.getLongitude());
        return CityResponse.from(cityRepository.save(city));
    }

    public CityResponse update(UUID id, CityRequest request) {
        City city = getEntityById(id);
        Region region = regionService.getEntityById(request.getRegionId());
        String slug = resolveSlug(request.getSlug(), request.getName());
        if (!city.getSlug().equals(slug) && cityRepository.existsByRegionIdAndSlug(region.getId(), slug)) {
            throw new ApiException("CITY_SLUG_EXISTS", "Ce slug de ville existe deja dans cette region", HttpStatus.CONFLICT);
        }

        city.setRegion(region);
        city.setName(request.getName());
        city.setSlug(slug);
        city.setLatitude(request.getLatitude());
        city.setLongitude(request.getLongitude());
        return CityResponse.from(cityRepository.save(city));
    }

    private String resolveSlug(String slug, String name) {
        if (slug != null && !slug.isBlank()) {
            return slug;
        }
        return SlugUtil.slugify(name);
    }
}
