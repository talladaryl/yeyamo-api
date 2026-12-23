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
        boolean certified,
        /**
         * T2-A 1.3. Si le CONTENU de ce profil est ouvert a ce spectateur.
         *
         * <p>Champ AJOUTE en fin de record ; aucun champ existant ne change.</p>
         */
        boolean contentVisible) {

    /** Sans information de certification : conserve pour les appelants d'avant C5. */
    public static PublicProfileResponse from(UserProfile p) {
        return from(p, false);
    }

    /** Conservee pour les appelants d'avant T2-A : le contenu est repute ouvert. */
    public static PublicProfileResponse from(UserProfile p, boolean certified) {
        return from(p, certified, true);
    }

    /** La fiche publique, en disant si le contenu est ouvert (T2-A 1.3). */
    public static PublicProfileResponse from(UserProfile p, boolean certified, boolean contentVisible) {
        return new PublicProfileResponse(p.getId(), p.getDisplayName(), p.getAvatarUrl(),
                contentVisible ? p.getBio() : null,
                p.getLanguage(), p.getVisibility(), p.getCreatedAt(), certified, contentVisible);
    }
}
