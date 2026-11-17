package com.yeyamo_mobile.api.user_service.interfaces.rest.dto;

import java.util.UUID;

import com.yeyamo_mobile.api.user_service.domain.model.AccountState;
import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;

/**
 * Public identity needed to render a social content author.  Content records
 * deliberately use the immutable auth subject while social actions use the
 * profile UUID, so both identifiers must be returned together.
 *
 * <p>Une identite est rendue pour <em>chaque</em> identifiant demande, meme
 * quand le profil est masque ou efface : sans cela le mobile ne pouvait pas
 * distinguer « compte supprime » de « profil indisponible », et affichait le
 * meme repli dans les deux cas. {@code accountState} porte cette distinction ;
 * les profils non visibles n'exposent rien d'autre que ce repli.</p>
 */
public record FeedAuthorIdentityResponse(
        UUID profileId,
        String authUserId,
        String displayName,
        String avatarUrl,
        boolean isFollowing,
        AccountState accountState) {

    /** Le repli affiche pour un profil que ce spectateur ne peut pas voir. */
    private static final String UNAVAILABLE_DISPLAY_NAME = "Profil indisponible";

    public static FeedAuthorIdentityResponse from(UserProfile profile, boolean isFollowing) {
        return new FeedAuthorIdentityResponse(
                profile.getId(),
                profile.getAuthUserId(),
                profile.getDisplayName(),
                profile.getAvatarUrl(),
                isFollowing,
                AccountState.ACTIVE);
    }

    /**
     * Un compte efface : le nom est le libelle du domaine, jamais l'ancien nom.
     *
     * <p>{@code profileId} est conserve pour que le mobile puisse regrouper les
     * contenus du meme auteur, mais l'avatar est nul et l'application ne propose
     * aucun lien vers ce profil.</p>
     */
    public static FeedAuthorIdentityResponse deleted(UserProfile profile) {
        return new FeedAuthorIdentityResponse(
                profile.getId(),
                profile.getAuthUserId(),
                UserProfile.DELETED_DISPLAY_NAME,
                null,
                false,
                AccountState.DELETED);
    }

    /**
     * Un profil que ce spectateur ne peut pas voir : prive, en attente de
     * suppression, ou inexistant.
     *
     * <p>Aucun champ du profil n'est expose, pas meme son identifiant social :
     * la raison du masquage ne doit pas etre devinable.</p>
     */
    public static FeedAuthorIdentityResponse unavailable(String authUserId) {
        return new FeedAuthorIdentityResponse(
                null,
                authUserId,
                UNAVAILABLE_DISPLAY_NAME,
                null,
                false,
                AccountState.UNAVAILABLE);
    }
}
