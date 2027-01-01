package com.yeyamo_mobile.api.user_service.application;

import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.time.ZoneId;
import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.user_service.application.exception.UserProfileException;
import com.yeyamo_mobile.api.user_service.application.port.OutboxPort;
import com.yeyamo_mobile.api.user_service.domain.model.DisplayNames;
import com.yeyamo_mobile.api.user_service.domain.model.Language;
import com.yeyamo_mobile.api.user_service.domain.model.ProfileVisibility;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;
import com.yeyamo_mobile.api.user_service.domain.port.UserProfileRepository;
import com.yeyamo_mobile.shared.country.CountryConfigClient;

@Service
public class UserProfileService {
    private final UserProfileRepository repository;
    private final OutboxPort outbox;
    private final CountryConfigClient countries;
    private final com.yeyamo_mobile.api.user_service.infrastructure.client.CategoryValidationClient categories;
    private final long activityThrottleSeconds;

    public UserProfileService(UserProfileRepository repository, OutboxPort outbox) {
        this(repository, outbox, null, null, 300);
    }

    @Autowired
    public UserProfileService(UserProfileRepository repository, OutboxPort outbox, CountryConfigClient countries,
            com.yeyamo_mobile.api.user_service.infrastructure.client.CategoryValidationClient categories,
            @Value("${yeyamo.user.activity-throttle-seconds:300}") long activityThrottleSeconds) {
        this.repository = repository;
        this.outbox = outbox;
        this.countries = countries;
        this.categories = categories;
        this.activityThrottleSeconds = Math.max(60, activityThrottleSeconds);
    }

    @Transactional
    public UserProfile createFromIdentity(String authUserId, String displayName, String correlationId) {
        return repository.findByAuthUserId(authUserId).orElseGet(() -> {
            UserProfile saved = repository.save(UserProfile.create(authUserId, displayName));
            append("profile.created", saved, authUserId, correlationId);
            return saved;
        });
    }

    @Transactional
    public UserProfile createFromIdentityWithLocation(String authUserId, String displayName, 
            String countryCode, UUID cityId, String preferredLanguageCode, String timezone, String correlationId) {
        return repository.findByAuthUserId(authUserId).map(existing ->
                completeInitialLocation(existing, countryCode, cityId, preferredLanguageCode, timezone, correlationId))
                .orElseGet(() -> {
            UserProfile profile = UserProfile.create(authUserId, displayName);
            applyInitialLocation(profile, countryCode, cityId, preferredLanguageCode, timezone);
            UserProfile saved = repository.save(profile);
            append("profile.created", saved, authUserId, correlationId);
            return saved;
        });
    }

    /**
     * La regle du nom affiche, appliquee aux mises a jour explicites.
     *
     * <p>Meme regle qu'a l'inscription ({@code auth-service}
     * {@code DisplayNameRule}) et que sur le mobile
     * ({@code src/utils/validation.ts}).</p>
     */
    private void requireDisplayName(String displayName) {
        if (DisplayNames.sanitize(displayName) == null) {
            throw new UserProfileException("DISPLAY_NAME_INVALID",
                    "Le nom affiché doit contenir entre 2 et 50 caractères, au moins une lettre, et aucun « @ »",
                    HttpStatus.BAD_REQUEST);
        }
    }

    @Transactional(readOnly = true)
    public UserProfile me(String authUserId) { return byAuthUserId(authUserId); }

    @Transactional
    public UserProfile getOrCreate(String authUserId, String displayName, String correlationId) {
        return repository.findByAuthUserId(authUserId)
                .orElseGet(() -> createFromIdentity(authUserId, displayName, correlationId));
    }

    /**
     * Materialises the registration country from the signed access token when a
     * client reaches {@code /users/me} before the asynchronous user.created
     * event.  This makes the profile usable immediately after registration
     * while the Kafka event remains the durable identity synchronisation path.
     */
    @Transactional
    public UserProfile getOrCreateWithInitialLocation(String authUserId, String displayName,
            String countryCode, UUID cityId, String preferredLanguageCode, String timezone,
            String correlationId) {
        return createFromIdentityWithLocation(authUserId, displayName, countryCode, cityId,
                preferredLanguageCode, timezone, correlationId);
    }

    /**
     * La fiche publique d'un profil (T2-A 1.3).
     *
     * <p>Un compte ACTIF n'est plus refuse, meme prive : il repond avec son nom,
     * son avatar et son badge, et l'appelant lit {@code isContentVisibleTo} pour
     * savoir s'il doit masquer le contenu. Refuser faisait afficher
     * « Profil indisponible » pour un compte parfaitement vivant.</p>
     *
     * <p>Restent refuses, avec le meme code et le meme statut qu'avant : un
     * profil efface et un profil masque pendant le delai de suppression.</p>
     */
    @Transactional(readOnly = true)
    public UserProfile publicProfile(UUID id, String requesterAuthUserId) {
        UserProfile profile = repository.findById(id).orElseThrow(() -> notFound());
        if (!profile.isNamedTo(requesterAuthUserId)) {
            throw new UserProfileException("PROFILE_NOT_ACCESSIBLE", "Ce profil n'est pas accessible", HttpStatus.FORBIDDEN);
        }
        return profile;
    }

    @Transactional(readOnly = true)
    public Page<UserProfile> search(String query, Pageable pageable) { return repository.searchPublic(query, pageable); }

    @Transactional
    public UserProfile update(String authUserId, String displayName, String avatarUrl, String bio, Language language,
            ProfileVisibility visibility, String correlationId) {
        // L'ecran « Modifier le profil » envoie le nom sur PUT /users/me. Le
        // domaine retomberait sur le libelle neutre ; ici, un nom invalide doit
        // etre refuse, avec le meme code que l'inscription, pour que le mobile
        // puisse l'afficher sous le champ.
        requireDisplayName(displayName);
        UserProfile profile = byAuthUserId(authUserId);
        profile.update(displayName, avatarUrl, bio, language, visibility);
        UserProfile saved = repository.save(profile);
        append("profile.updated", saved, authUserId, correlationId);
        return saved;
    }

    @Transactional
    public UserProfile updatePreferences(String authUserId, boolean notifications, boolean locationSharing,
            Long preferredRegionId, String correlationId) {
        UserProfile profile = byAuthUserId(authUserId);
        profile.updatePreferences(notifications, locationSharing, preferredRegionId);
        UserProfile saved = repository.save(profile);
        append("profile.preferences_updated", saved, authUserId, correlationId);
        return saved;
    }

    @Transactional
    public UserProfile updateLocation(String authUserId, String countryCode, UUID adminLevel1Id, UUID adminLevel2Id,
            UUID cityId, UUID localityId, String timezone, String correlationId) {
        UserProfile profile = byAuthUserId(authUserId);
        String selectedCountry = countryCode == null || countryCode.isBlank() ? profile.getCountryCode() : countryCode;
        validateCountryAndCity(selectedCountry, cityId);
        validateTimezone(timezone);
        boolean countryChanged = countryCode != null && !countryCode.equals(profile.getCountryCode());
        profile.updateLocation(countryCode, adminLevel1Id, adminLevel2Id, cityId, localityId, timezone);
        UserProfile saved = repository.save(profile);
        appendLocationEvent("profile.location_updated", saved, authUserId, correlationId);
        appendLocationEvent("UserLocationUpdated", saved, authUserId, correlationId);
        if (countryChanged) appendLocationEvent("UserCountrySelected", saved, authUserId, correlationId);
        return saved;
    }

    @Transactional
    public UserProfile updateLanguagePreferences(String authUserId, String preferredLanguageCode,
            java.util.Set<String> contentLanguages,
            com.yeyamo_mobile.api.user_service.domain.model.Language interfaceLanguage,
            String correlationId) {
        UserProfile profile = byAuthUserId(authUserId);
        profile.updateLanguagePreferences(preferredLanguageCode, contentLanguages, interfaceLanguage);
        UserProfile saved = repository.save(profile);
        appendLanguageEvent("profile.language_updated", saved, authUserId, correlationId);
        appendLanguageEvent("UserLanguageUpdated", saved, authUserId, correlationId);
        return saved;
    }

    @Transactional
    public UserProfile updateDiscoveryPreferences(String authUserId, java.util.Set<String> contentCountries,
            Integer localRadiusKm, Boolean discoverAfricanContent, String preferredCurrencyCode, String correlationId) {
        UserProfile profile = byAuthUserId(authUserId);
        validateContentCountries(contentCountries);
        profile.updateDiscoveryPreferences(contentCountries, localRadiusKm,
                discoverAfricanContent != null ? discoverAfricanContent : profile.isDiscoverAfricanContent(),
                preferredCurrencyCode);
        UserProfile saved = repository.save(profile);
        appendDiscoveryEvent("profile.discovery_preferences_updated", saved, authUserId, correlationId);
        appendDiscoveryEvent("UserDiscoveryPreferencesUpdated", saved, authUserId, correlationId);
        return saved;
    }

    @Transactional
    public void delete(String authUserId, String correlationId) {
        UserProfile profile = byAuthUserId(authUserId);
        profile.delete();
        UserProfile saved = repository.save(profile);
        append("profile.deleted", saved, authUserId, correlationId);
    }

    private UserProfile byAuthUserId(String id) {
        return repository.findByAuthUserId(id).orElseThrow(() -> notFound());
    }

    private UserProfileException notFound() {
        return new UserProfileException("PROFILE_NOT_FOUND", "Profil utilisateur introuvable", HttpStatus.NOT_FOUND);
    }

    private void validateCountryAndCity(String countryCode, UUID cityId) {
        if (countryCode == null || countryCode.isBlank()) {
            if (cityId != null) throw new UserProfileException("COUNTRY_REQUIRED", "Un pays est requis pour choisir une ville", HttpStatus.BAD_REQUEST);
            return;
        }
        if (countries == null) return; // compatibility constructor reserved for isolated domain tests
        try {
            countries.getCountry(countryCode);
            countries.validateCity(countryCode, cityId);
        } catch (CountryConfigClient.CountryConfigException exception) {
            throw new UserProfileException("COUNTRY_CONFIGURATION_REJECTED", exception.getMessage(), HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private void validateContentCountries(java.util.Set<String> contentCountries) {
        if (contentCountries == null || countries == null) return;
        try {
            contentCountries.forEach(countries::getCountry);
        } catch (CountryConfigClient.CountryConfigException exception) {
            throw new UserProfileException("COUNTRY_CONFIGURATION_REJECTED", exception.getMessage(), HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private void validateTimezone(String timezone) {
        if (timezone == null || timezone.isBlank()) return;
        try { ZoneId.of(timezone); }
        catch (RuntimeException exception) { throw new UserProfileException("TIMEZONE_INVALID", "Fuseau horaire IANA invalide", HttpStatus.BAD_REQUEST); }
    }

    @Transactional
    public UserProfile updateInterests(String authUserId, java.util.Set<String> categoryCodes,
            boolean completeOnboarding, String correlationId) {
        java.util.Set<String> normalized = categoryCodes == null ? java.util.Set.of() : categoryCodes.stream()
                .filter(java.util.Objects::nonNull).map(String::trim).filter(value -> !value.isEmpty())
                .map(value -> value.toLowerCase(java.util.Locale.ROOT))
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
        if (categories != null) categories.validate(normalized);
        UserProfile profile = byAuthUserId(authUserId);
        profile.updateInterests(normalized, completeOnboarding);
        UserProfile saved = repository.save(profile);
        Map<String,Object> payload = new LinkedHashMap<>();
        payload.put("profileId", saved.getId().toString());
        payload.put("authUserId", saved.getAuthUserId());
        payload.put("interestCodes", saved.getInterestCodes());
        payload.put("interestsOnboardingCompleted", saved.isInterestsOnboardingCompleted());
        outbox.append("profile.interests_updated", saved.getId(), authUserId, correlationId, payload);
        return saved;
    }

    /**
     * Note l'activite du compte (T2-A 7.1 et 7.2).
     *
     * <p><strong>Le defaut corrige.</strong> Cette methode chargeait le profil
     * ENTIER et le reecrivait : Hibernate emettait un {@code update} portant
     * toutes les colonnes, avec le verrou optimiste dans sa clause
     * {@code where}. Deux appels a quelques millisecondes d'intervalle -- le
     * mobile en envoyait deux -- et le second echouait en
     * {@code ObjectOptimisticLockingFailureException}, rendu en 500. Et un champ
     * modifie au meme instant par un autre ecran etait ecrase au passage.</p>
     *
     * <p>L'ecriture est desormais un {@code UPDATE} cible, sans verrou et sans
     * increment de version : elle ne peut plus echouer sur un conflit, et ne
     * peut plus rien ecraser. La lecture qui suit sert uniquement a rendre la
     * reponse, inchangee -- la route rend toujours le profil complet.</p>
     */
    @Transactional
    public UserProfile recordActivity(String authUserId, boolean login) {
        repository.touchActivity(authUserId, login, Instant.now(), activityThrottleSeconds);
        return byAuthUserId(authUserId);
    }

    @Transactional(readOnly = true)
    public List<String> inactiveBefore(Instant before, int limit) {
        return repository.findInactiveAuthUserIds(before, limit);
    }

    /**
     * Les noms affiches de ces comptes, en UNE requete (CP 8.2).
     *
     * <p>Pour les services qui composent un message et n'ont que des
     * identifiants : notification-service rendait « 52 vous avez recu un
     * message » parce qu'aucune route ne lui permettait de resoudre un nom.</p>
     *
     * <p><strong>Le nom affiche, et rien d'autre.</strong> Ni adresse, ni
     * telephone, ni pays : un message n'a besoin que de cela, et une route
     * interne ne doit pas devenir une fuite de profil. La visibilite du profil
     * n'entre pas en jeu : le nom est deja lu par l'auteur du contenu et par le
     * destinataire du message -- un profil prive ne cache pas son nom a qui
     * recoit son message.</p>
     *
     * <p>Un compte inconnu n'apparait tout simplement pas dans la reponse :
     * l'appelant le remplace par son propre repli, « Quelqu'un ».</p>
     */
    @Transactional(readOnly = true)
    public List<DisplayNameView> displayNames(List<String> authUserIds) {
        if (authUserIds == null || authUserIds.isEmpty()) return List.of();
        List<String> requested = authUserIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .limit(100)
                .toList();
        if (requested.isEmpty()) return List.of();
        return repository.findByAuthUserIdIn(requested).stream()
                .map(profile -> new DisplayNameView(profile.getAuthUserId(), profile.getDisplayName()))
                .toList();
    }

    /** Un identifiant de compte et le nom qu'il affiche. Rien de plus. */
    public record DisplayNameView(String authUserId, String displayName) {}

    /**
     * The identity event is authoritative only for fields supplied at account
     * creation.  It may arrive after an empty profile was lazily created by
     * {@code GET /users/me}; complete only missing initial values and never
     * overwrite a later user preference.
     */
    private UserProfile completeInitialLocation(UserProfile profile, String countryCode, UUID cityId,
            String preferredLanguageCode, String timezone, String correlationId) {
        if (!applyInitialLocation(profile, countryCode, cityId, preferredLanguageCode, timezone)) {
            return profile;
        }
        UserProfile saved = repository.save(profile);
        appendLocationEvent("profile.location_updated", saved, saved.getAuthUserId(), correlationId);
        return saved;
    }

    private boolean applyInitialLocation(UserProfile profile, String countryCode, UUID cityId,
            String preferredLanguageCode, String timezone) {
        boolean changed = false;
        if (!hasText(profile.getCountryCode()) && hasText(countryCode)) {
            profile.setCountryCode(countryCode);
            changed = true;
        }
        if (profile.getCityId() == null && cityId != null) {
            profile.setCityId(cityId);
            changed = true;
        }
        if (!hasText(profile.getPreferredLanguageCode()) && hasText(preferredLanguageCode)) {
            profile.setPreferredLanguageCode(preferredLanguageCode);
            changed = true;
        }
        if (!hasText(profile.getTimezone()) && hasText(timezone)) {
            profile.setTimezone(timezone);
            changed = true;
        }
        return changed;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private void append(String type, UserProfile p, String actor, String correlationId) {
        Map<String,Object> payload = new LinkedHashMap<>();
        payload.put("profileId", p.getId().toString()); payload.put("authUserId", p.getAuthUserId());
        payload.put("displayName", p.getDisplayName()); payload.put("status", p.getStatus().name());
        payload.put("avatarUrl", p.getAvatarUrl());
        payload.put("language", p.getLanguage().name()); payload.put("notificationsEnabled", p.isNotificationsEnabled());
        payload.put("locationSharingEnabled", p.isLocationSharingEnabled()); payload.put("preferredRegionId", p.getPreferredRegionId());
        payload.put("countryCode", p.getCountryCode());
        payload.put("languageCode", p.getPreferredLanguageCode());
        outbox.append(type, p.getId(), actor, correlationId, payload);
    }

    private void appendLocationEvent(String type, UserProfile p, String actor, String correlationId) {
        Map<String,Object> payload = new LinkedHashMap<>();
        payload.put("profileId", p.getId().toString());
        payload.put("authUserId", p.getAuthUserId());
        payload.put("countryCode", p.getCountryCode());
        payload.put("adminLevel1Id", p.getAdminLevel1Id() != null ? p.getAdminLevel1Id().toString() : null);
        payload.put("adminLevel2Id", p.getAdminLevel2Id() != null ? p.getAdminLevel2Id().toString() : null);
        payload.put("cityId", p.getCityId() != null ? p.getCityId().toString() : null);
        payload.put("localityId", p.getLocalityId() != null ? p.getLocalityId().toString() : null);
        payload.put("timezone", p.getTimezone());
        outbox.append(type, p.getId(), actor, correlationId, payload);
    }

    private void appendLanguageEvent(String type, UserProfile p, String actor, String correlationId) {
        Map<String,Object> payload = new LinkedHashMap<>();
        payload.put("profileId", p.getId().toString());
        payload.put("authUserId", p.getAuthUserId());
        payload.put("countryCode", p.getCountryCode());
        payload.put("preferredLanguageCode", p.getPreferredLanguageCode());
        payload.put("languageCode", p.getPreferredLanguageCode());
        payload.put("contentLanguages", p.getContentLanguages());
        /*
         * T1. La langue de l'INTERFACE part aussi dans l'evenement. C'est elle
         * que notification-service devra recopier dans
         * `notification_preferences.locale` en T4, pour que le modele anglais
         * de V19 soit enfin choisi : aujourd'hui cette colonne reste a 'fr'
         * pour tout le monde. Ajout de champ optionnel -- un consommateur qui
         * l'ignore se comporte comme avant.
         */
        payload.put("interfaceLanguage", p.getLanguage() == null ? null : p.getLanguage().name());
        outbox.append(type, p.getId(), actor, correlationId, payload);
    }

    private void appendDiscoveryEvent(String type, UserProfile p, String actor, String correlationId) {
        Map<String,Object> payload = new LinkedHashMap<>();
        payload.put("profileId", p.getId().toString());
        payload.put("authUserId", p.getAuthUserId());
        payload.put("countryCode", p.getCountryCode());
        payload.put("languageCode", p.getPreferredLanguageCode());
        payload.put("contentCountries", p.getContentCountries());
        payload.put("localRadiusKm", p.getLocalRadiusKm());
        payload.put("discoverAfricanContent", p.isDiscoverAfricanContent());
        payload.put("preferredCurrencyCode", p.getPreferredCurrencyCode());
        outbox.append(type, p.getId(), actor, correlationId, payload);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public java.util.Optional<String> interfaceLanguage(String authUserId) {
        return repository.findByAuthUserId(authUserId).map(UserProfile::getLanguage)
                .map(language -> language == Language.ENGLISH ? "en" : "fr");
    }
}
