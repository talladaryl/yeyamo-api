package com.yeyamo_mobile.api.user_service.interfaces.rest.dto;

import java.util.UUID;

import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;

public record UserProfileSummaryResponse(
        UUID id,
        String authUserId,
        String displayName,
        String avatarUrl,
        String bio,
        boolean isFollowing,
        long followersCount,
        long followingCount,
        /**
         * C5 K2. Partenaire certifie : son dossier est {@code APPROVED}.
         *
         * <p>Champ AJOUTE en fin de record ; aucun champ existant ne change, et un
         * client qui ne le lit pas encore continue de fonctionner.</p>
         */
        boolean certified) {

    /**
     * Sans information de certification.
     *
     * <p>Conservee pour les appelants qui n'ont pas de raison de la calculer --
     * une liste d'abonnes, une activite de reseau. Ils ne portent pas de badge, et
     * ne le pretendent pas.</p>
     */
    public static UserProfileSummaryResponse from(UserProfile p, boolean isFollowing, long followersCount, long followingCount) {
        return from(p, isFollowing, followersCount, followingCount, false);
    }

    public static UserProfileSummaryResponse from(UserProfile p, boolean isFollowing, long followersCount,
            long followingCount, boolean certified) {
        return new UserProfileSummaryResponse(
                p.getId(),
                p.getAuthUserId(),
                p.getDisplayName(),
                p.getAvatarUrl(),
                p.getBio(),
                isFollowing,
                followersCount,
                followingCount,
                certified);
    }

    public static UserProfileSummaryResponse fromBasic(UserProfile p) {
        return new UserProfileSummaryResponse(
                p.getId(),
                p.getAuthUserId(),
                p.getDisplayName(),
                p.getAvatarUrl(),
                p.getBio(),
                false,
                0,
                0,
                false);
    }
}
