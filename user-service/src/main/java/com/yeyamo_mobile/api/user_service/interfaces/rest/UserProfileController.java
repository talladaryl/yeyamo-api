package com.yeyamo_mobile.api.user_service.interfaces.rest;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo_mobile.api.user_service.application.UserProfileService;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.MyProfileResponse;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.PublicProfileResponse;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.UpdateDiscoveryPreferencesRequest;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.UpdateLanguageRequest;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.UpdateLocationRequest;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.UpdatePreferencesRequest;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.UpdateProfileRequest;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.UpdateInterestsRequest;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/users")
public class UserProfileController {
    private final UserProfileService service;
    /** C5 K2. Qui porte le badge « partenaire certifie ». */
    private final com.yeyamo_mobile.api.user_service.partner.PartnerCertificationService certification;

    public UserProfileController(UserProfileService service,
            com.yeyamo_mobile.api.user_service.partner.PartnerCertificationService certification) {
        this.service = service;
        this.certification = certification;
    }

    /**
     * CP 3.1. Le point unique par lequel toute reponse de profil propre passe.
     *
     * <p>Sans lui, chaque route aurait eu a penser a la certification, et c'est
     * exactement l'oubli qu'on repare : {@code GET /users/me} ne la portait pas,
     * alors que les identites des tiers l'avaient depuis C5 K2.</p>
     */
    private MyProfileResponse mine(String authUserId, com.yeyamo_mobile.api.user_service.domain.model.UserProfile profile) {
        return MyProfileResponse.from(profile, certification.isCertified(authUserId));
    }

    @GetMapping("/me")
    public MyProfileResponse me(JwtAuthenticationToken authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        // Aucun nom n'est devine ici. Le nom affiche arrive par user.created ; si
        // le consommateur Kafka n'a pas encore ete servi, le profil nait avec le
        // libelle neutre de DisplayNames et l'evenement le corrigera. Le claim
        // « email » servait d'amorce : il ne sert plus.
        String displayName = null;
        // Auth-service signs the country chosen during registration into the
        // access token.  Materialise it here so the first authenticated call
        // cannot race the asynchronous user.created Kafka consumer and leave
        // Create without a country.
        String countryCode = authentication.getToken().getClaimAsString("country");
        return mine(authentication.getName(), service.getOrCreateWithInitialLocation(
                authentication.getName(), displayName, countryCode, null, null, null, correlationId));
    }

    @PutMapping("/me")
    public MyProfileResponse update(@Valid @RequestBody UpdateProfileRequest request, Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return mine(authentication.getName(), service.update(authentication.getName(), request.displayName(),
                request.avatarUrl(), request.bio(), request.language(), request.visibility(), correlationId));
    }

    @PatchMapping("/me/preferences")
    public MyProfileResponse preferences(@Valid @RequestBody UpdatePreferencesRequest request, Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return mine(authentication.getName(), service.updatePreferences(authentication.getName(),
                request.notificationsEnabled(), request.locationSharingEnabled(), request.preferredRegionId(),
                correlationId));
    }

    @PutMapping("/me/interests")
    public MyProfileResponse interests(@Valid @RequestBody UpdateInterestsRequest request, Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return mine(authentication.getName(), service.updateInterests(authentication.getName(), request.categoryCodes(),
                request.completeOnboarding(), correlationId));
    }

    @PostMapping("/me/activity")
    public MyProfileResponse activity(@RequestParam(defaultValue = "false") boolean login, Authentication authentication) {
        return mine(authentication.getName(), service.recordActivity(authentication.getName(), login));
    }

    /**
     * Update user location (country, city, administrative areas, timezone).
     * Endpoint: PATCH /api/v1/users/me/location
     */
    @PatchMapping("/me/location")
    public MyProfileResponse updateLocation(@Valid @RequestBody UpdateLocationRequest request,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return mine(authentication.getName(), service.updateLocation(authentication.getName(),
                request.countryCode(), request.adminLevel1Id(), request.adminLevel2Id(),
                request.cityId(), request.localityId(), request.timezone(), correlationId));
    }

    /**
     * Update user language preferences (preferred language and content languages).
     * Endpoint: PATCH /api/v1/users/me/language
     */
    @PatchMapping("/me/language")
    public MyProfileResponse updateLanguage(@Valid @RequestBody UpdateLanguageRequest request,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return mine(authentication.getName(), service.updateLanguagePreferences(authentication.getName(),
                request.preferredLanguageCode(), request.contentLanguages(), request.language(), correlationId));
    }

    /**
     * Update discovery preferences (content countries, local radius, African content, currency).
     * Endpoint: PATCH /api/v1/users/me/discovery-preferences
     */
    @PatchMapping("/me/discovery-preferences")
    public MyProfileResponse updateDiscoveryPreferences(@Valid @RequestBody UpdateDiscoveryPreferencesRequest request,
            Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return mine(authentication.getName(), service.updateDiscoveryPreferences(authentication.getName(),
                request.contentCountries(), request.localRadiusKm(), request.discoverAfricanContent(),
                request.preferredCurrencyCode(), correlationId));
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> delete(Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        service.delete(authentication.getName(), correlationId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}")
    public PublicProfileResponse byId(@PathVariable UUID id, Authentication authentication) {
        String viewer = authentication == null ? null : authentication.getName();
        var profile = service.publicProfile(id, viewer);
        // C5 K2. Le badge sur l'en-tete du profil : un seul statut le donne, APPROVED.
        // T2-A 1.3. Le profil est nomme meme s'il est prive ; `contentVisible` dit
        // a l'appelant s'il doit masquer le contenu.
        return PublicProfileResponse.from(profile, certification.isCertified(profile.getAuthUserId()),
                profile.isContentVisibleTo(viewer));
    }

    @GetMapping
    public Page<PublicProfileResponse> search(@RequestParam(defaultValue = "") String q, Pageable pageable) {
        return service.search(q, pageable).map(PublicProfileResponse::from);
    }

    /**
     * Le profil que designe un identifiant public, alias compris (T2-D 1.2).
     *
     * <p><strong>Pourquoi une route a part.</strong> L'application resolvait un
     * « @identifiant » par la RECHERCHE, en gardant la correspondance exacte sur
     * un identifiant qu'elle avait elle-meme calcule
     * ({@code (profile)/[username].tsx:92}). Cela ne peut pas marcher pour un
     * ALIAS -- un ancien identifiant n'est le nom d'affichage de personne, donc
     * la recherche ne le trouve pas -- et cela faisait dependre un lien d'un
     * index de recherche.</p>
     *
     * <p>Cette route lit l'identifiant COURANT, puis les alias. Un lien vers un
     * ancien identifiant mene donc au profil, et la reponse porte l'identifiant
     * courant : c'est la redirection demandee, faite par le serveur.</p>
     *
     * <p>404 quand l'identifiant ne designe personne, comme {@code /{id}} pour un
     * identifiant inconnu -- et non une liste vide, qui laisserait croire a un
     * resultat de recherche.</p>
     */
    @GetMapping("/handle/{handle}")
    public PublicProfileResponse byHandle(@PathVariable String handle, Authentication authentication) {
        if (handles == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, "Profil introuvable");
        }
        var entity = handles.resolve(handle).orElseThrow(() ->
                new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Profil introuvable"));
        return byId(entity.getId(), authentication);
    }

    /**
     * Injecte par mutateur et {@code required = false} : absent, la route rend 404
     * et le reste du controleur ne change pas.
     */
    private com.yeyamo_mobile.api.user_service.handle.PublicHandleService handles;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setHandles(com.yeyamo_mobile.api.user_service.handle.PublicHandleService value) {
        this.handles = value;
    }
}
