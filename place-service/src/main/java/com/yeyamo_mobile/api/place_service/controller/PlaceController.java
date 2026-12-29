package com.yeyamo_mobile.api.place_service.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.Authentication;

import com.yeyamo_mobile.api.place_service.dto.PlaceMediaUpdateRequest;
import com.yeyamo_mobile.api.place_service.dto.PlaceRequest;
import com.yeyamo_mobile.api.place_service.dto.PlaceResponse;
import com.yeyamo_mobile.api.place_service.dto.PlaceSummaryResponse;
import com.yeyamo_mobile.api.place_service.dto.PartnerPlaceResponse;
import com.yeyamo_mobile.api.place_service.dto.DirectionsResponse;
import com.yeyamo_mobile.api.place_service.service.DirectionsService;
import com.yeyamo_mobile.api.place_service.service.PlaceService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

@RestController
@RequestMapping("/api/v1/places")
@Validated
public class PlaceController {

    private final PlaceService placeService;
    private final DirectionsService directionsService;

    public PlaceController(PlaceService placeService, DirectionsService directionsService) {
        this.placeService = placeService;
        this.directionsService = directionsService;
    }

    @GetMapping("/nearby")
    public List<PlaceSummaryResponse> nearby(
            @RequestParam @NotNull @Min(-90) @Max(90) Double lat,
            @RequestParam @NotNull @Min(-180) @Max(180) Double lng,
            @RequestParam(defaultValue = "5") @DecimalMin("0.1") @DecimalMax("100") Double radiusKm,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Integer limit
    ) {
        return placeService.findNearby(lat, lng, radiusKm, categoryId, limit);
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('PARTNER')")
    public Page<PartnerPlaceResponse> myPublishedPlaces(Authentication authentication, Pageable pageable) {
        return placeService.findMyPublishedPlaces(authentication.getName(), pageable);
    }

    @GetMapping
    public Page<PlaceSummaryResponse> listPublished(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Long regionId,
            @RequestParam(required = false) UUID cityId,
            Pageable pageable) {
        return placeService.listPublished(categoryId, regionId, cityId, pageable);
    }

    @GetMapping("/directions")
    public DirectionsResponse directions(
            @RequestParam @NotNull @Min(-90) @Max(90) Double originLat,
            @RequestParam @NotNull @Min(-180) @Max(180) Double originLng,
            @RequestParam @NotNull @Min(-90) @Max(90) Double destLat,
            @RequestParam @NotNull @Min(-180) @Max(180) Double destLng,
            @RequestParam(defaultValue = "driving-car") @jakarta.validation.constraints.Pattern(regexp = "driving-car|foot-walking") String mode
    ) {
        return directionsService.directions(originLat, originLng, destLat, destLng, mode);
    }

    @GetMapping("/{id}")
    public PlaceResponse getById(@PathVariable UUID id) {
        return placeService.getById(id);
    }

    /**
     * Cree un lieu (F0.2 : avec une cle de tentative facultative).
     *
     * <p>L'en-tete {@code Idempotency-Key} est le MEME nom que celui du planning
     * d'aventure (AP 2.1) : un seul vocabulaire pour un seul mecanisme. Absent, le
     * comportement est celui d'avant -- la route d'administration et les anciens
     * clients ne changent pas.</p>
     *
     * <p><strong>201 au premier envoi, 201 au rejeu.</strong> Rendre 200 sur le
     * rejeu obligerait le mobile a distinguer les deux, pour une information dont
     * il n'a aucun usage : dans les deux cas, le lieu existe et c'est tout ce qui
     * compte. La consigne autorise l'un ou l'autre.</p>
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PlaceResponse create(@Valid @RequestBody PlaceRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Authentication authentication) {
        return placeService.create(request, authentication.getName(), idempotencyKey);
    }

    /**
     * Le lieu deja cree sous cette cle de tentative (F0.2).
     *
     * <p><strong>Pourquoi cette route existe.</strong> Le 28/12, le mobile a
     * abandonne a seize secondes sans statut, alors que le lieu allait etre cree
     * trois secondes plus tard. A l'expiration de son delai, l'application ne doit
     * pas conclure a l'echec : elle demande ici si son envoi a abouti.</p>
     *
     * <p><strong>Reservee au proprietaire.</strong> La recherche porte sur le
     * couple (partenaire, cle) et le partenaire doit appartenir a l'appelant --
     * verifie par le service. Une cle devinee ne rend donc rien.</p>
     *
     * <p>404 quand rien n'a ete cree : c'est la reponse qui dit « reessaie ».</p>
     */
    @GetMapping("/by-idempotency-key/{key}")
    public PlaceResponse findByIdempotencyKey(@PathVariable("key") String key,
            @RequestParam("partnerId") UUID partnerId, Authentication authentication) {
        return placeService.findByIdempotencyKeyAuthorized(partnerId, key, authentication.getName());
    }

    @PutMapping("/{id}")
    public PlaceResponse update(@PathVariable UUID id, @Valid @RequestBody PlaceRequest request, Authentication authentication) {
        boolean admin = isAdmin(authentication);
        return placeService.updateAuthorized(id, request, authentication.getName(), admin);
    }

    /**
     * Remplace la GALERIE d'un lieu, et rien d'autre (P2 e).
     *
     * <p><strong>Pourquoi une route dediee.</strong> {@code PUT /places/{id}}
     * applique la requete ENTIERE : categorie, region, ville, nom, coordonnees,
     * adresse. Pour ajouter une photo a un lieu existant, l'application devrait
     * donc relire tout le lieu et tout le renvoyer -- et le moindre champ oublie
     * l'effacerait. Les six lieux publies en production n'ont aucune photo ; leur
     * en ajouter ne doit pas pouvoir casser leur fiche.</p>
     *
     * <p>Les memes controles de propriete que la mise a jour : le lieu appartient
     * au partenaire du compte, et ce partenaire est approuve. Un administrateur
     * passe outre, comme ailleurs.</p>
     */
    @PatchMapping("/{id}/media")
    public PlaceResponse updateMedia(@PathVariable UUID id,
            @Valid @RequestBody PlaceMediaUpdateRequest request, Authentication authentication) {
        return placeService.updateMediaAuthorized(id, request.getMedia(), authentication.getName(),
                isAdmin(authentication));
    }

    private static boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream().anyMatch(authority ->
                authority.getAuthority().equals("ROLE_ADMIN") || authority.getAuthority().equals("ROLE_SUPER_ADMIN"));
    }
}
