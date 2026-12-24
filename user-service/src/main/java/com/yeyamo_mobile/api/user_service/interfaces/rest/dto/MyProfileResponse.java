package com.yeyamo_mobile.api.user_service.interfaces.rest.dto;

import java.time.Instant;
import java.util.UUID;
import java.util.Set;

import com.yeyamo_mobile.api.user_service.domain.model.Language;
import com.yeyamo_mobile.api.user_service.domain.model.ProfileStatus;
import com.yeyamo_mobile.api.user_service.domain.model.ProfileVisibility;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;

public record MyProfileResponse(
        UUID id,
        String displayName,
        String avatarUrl,
        String bio,
        Language language,
        ProfileVisibility visibility,
        ProfileStatus status,
        boolean notificationsEnabled,
        boolean locationSharingEnabled,
        Long preferredRegionId,
        String countryCode,
        UUID adminLevel1Id,
        UUID adminLevel2Id,
        UUID cityId,
        UUID localityId,
        String preferredLanguageCode,
        String timezone,
        String preferredCurrencyCode,
        Set<String> contentCountries,
        Set<String> contentLanguages,
        Integer localRadiusKm,
        boolean discoverAfricanContent,
        Set<String> interestCodes,
        boolean interestsOnboardingCompleted,
        Instant lastLoginAt,
        Instant lastActiveAt,
        Instant createdAt,
        Instant updatedAt,
        /**
         * CP 3.1. Partenaire certifie : le dossier partenaire est {@code APPROVED}.
         *
         * <p>Champ AJOUTE, jamais renomme ni retire. Il manquait, et c'est ce qui
         * privait une personne du badge SUR SON PROPRE PROFIL : les identites des
         * tiers le portaient deja ({@link PublicProfileResponse},
         * {@link FeedAuthorIdentityResponse}), mais {@code GET /users/me} non --
         * le controleur injectait pourtant deja le service de certification, pour
         * ses autres routes.</p>
         */
        boolean certified,
        /**
         * Son propre identifiant public, « @nom-du-partenaire » (T2-D 1.2).
         *
         * <p>Ajout de champ OPTIONNEL, en fin de record. {@code null} tant que le
         * rattrapage n'est pas passe : l'application retombe alors sur le calcul
         * local d'avant, donc aucune regression.</p>
         */
        String username) {
    /** La forme d'avant CP 3.1 : aucun appelant ne sait encore la certification. */
    public static MyProfileResponse from(UserProfile p) {
        return from(p, false);
    }

    public static MyProfileResponse from(UserProfile p, boolean certified) {
        return new MyProfileResponse(p.getId(), p.getDisplayName(), p.getAvatarUrl(), p.getBio(), p.getLanguage(),
                p.getVisibility(), p.getStatus(), p.isNotificationsEnabled(), p.isLocationSharingEnabled(),
                p.getPreferredRegionId(), p.getCountryCode(), p.getAdminLevel1Id(), p.getAdminLevel2Id(),
                p.getCityId(), p.getLocalityId(), p.getPreferredLanguageCode(), p.getTimezone(),
                p.getPreferredCurrencyCode(), Set.copyOf(p.getContentCountries()), Set.copyOf(p.getContentLanguages()),
                p.getLocalRadiusKm(), p.isDiscoverAfricanContent(), Set.copyOf(p.getInterestCodes()),
                p.isInterestsOnboardingCompleted(), p.getLastLoginAt(), p.getLastActiveAt(), p.getCreatedAt(),
                p.getUpdatedAt(), certified, p.getPublicHandle());
    }
}
