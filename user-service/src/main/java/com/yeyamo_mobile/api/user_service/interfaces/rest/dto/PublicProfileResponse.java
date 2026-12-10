package com.yeyamo_mobile.api.user_service.interfaces.rest.dto;

import java.time.Instant;
import java.util.UUID;

import com.yeyamo_mobile.api.user_service.domain.model.Language;
import com.yeyamo_mobile.api.user_service.domain.model.ProfileVisibility;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;

public record PublicProfileResponse(
        UUID id,
        String displayName,
        String avatarUrl,
        String bio,
        Language language,
        ProfileVisibility visibility,
        Instant createdAt,
        /**
         * C5 K2. Partenaire certifie : son dossier est {@code APPROVED}.
         *
         * <p>Champ AJOUTE en fin de record ; aucun champ existant ne change.</p>
         */
        boolean certified) {

    /** Sans information de certification : conserve pour les appelants d'avant C5. */
    public static PublicProfileResponse from(UserProfile p) {
        return from(p, false);
    }

    public static PublicProfileResponse from(UserProfile p, boolean certified) {
        return new PublicProfileResponse(p.getId(), p.getDisplayName(), p.getAvatarUrl(), p.getBio(),
                p.getLanguage(), p.getVisibility(), p.getCreatedAt(), certified);
    }
}
