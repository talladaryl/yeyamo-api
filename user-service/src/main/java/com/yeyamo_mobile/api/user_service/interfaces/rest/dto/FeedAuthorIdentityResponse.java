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
        AccountState accountState,
        /**
         * C5 K2. Partenaire certifie : son dossier est {@code APPROVED}.
         *
         * <p>Champ AJOUTE en fin de record, aucun champ existant n'est renomme ni
         * retire : un client qui ne le lit pas encore continue de fonctionner.</p>
         *
         * <p>Faux pour tout autre statut, suspension comprise, et faux pour un
         * profil efface ou indisponible -- on ne certifie pas ce qu'on ne montre
         * pas.</p>
         */
        boolean certified) {

    /** Le repli affiche pour un profil que ce spectateur ne peut pas voir. */
    private static final String UNAVAILABLE_DISPLAY_NAME = "Profil indisponible";

    /**
     * Le repli affiche pour un compte qui n'a pas (encore) de profil social.
     *
     * <p>T2-A 1.4. Distinct de « Profil indisponible », qui annonce un refus :
     * ici il n'y a rien a refuser, le compte existe simplement sans profil --
     * un compte de console, ou un compte dont l'evenement d'identite s'est
     * perdu. Jamais nul, et jamais l'identifiant : afficher « 4 » ou
     * « Utilisateur 4 » revient a montrer une cle interne.</p>
     */
    private static final String UNKNOWN_DISPLAY_NAME = "Compte YeYamo";

    public static FeedAuthorIdentityResponse from(UserProfile profile, boolean isFollowing) {
        return from(profile, isFollowing, false);
    }

    /** La meme identite, en disant si ce compte est un partenaire certifie (C5 K2). */
    public static FeedAuthorIdentityResponse from(UserProfile profile, boolean isFollowing, boolean certified) {
        return new FeedAuthorIdentityResponse(
                profile.getId(),
                profile.getAuthUserId(),
                profile.getDisplayName(),
                profile.getAvatarUrl(),
                isFollowing,
                AccountState.ACTIVE,
                certified);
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
                AccountState.DELETED,
                false);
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
                AccountState.UNAVAILABLE,
                false);
    }

    /**
     * Un compte sans profil social (T2-A 1.4).
     *
     * <p>Le nom de repli est neutre et lisible ; il n'expose aucun identifiant et
     * n'est jamais nul. {@code accountState} reste {@code UNAVAILABLE} parce
     * qu'il n'y a aucun profil a ouvrir -- l'application n'offre donc aucun lien,
     * mais elle affiche un nom au lieu d'un refus.</p>
     */
    public static FeedAuthorIdentityResponse unknown(String authUserId) {
        return new FeedAuthorIdentityResponse(
                null,
                authUserId,
                UNKNOWN_DISPLAY_NAME,
                null,
                false,
                AccountState.UNAVAILABLE,
                false);
    }
}
