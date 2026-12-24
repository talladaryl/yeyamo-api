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
        boolean certified,
        /**
         * T2-A 1.3. Si le CONTENU de ce profil est ouvert a ce spectateur.
         *
         * <p>Champ AJOUTE en fin de record ; aucun champ existant ne change. Un
         * profil prive repond desormais 200 avec son nom, son avatar et son
         * badge, et ce drapeau a faux : c'est l'ecran qui masque les
         * publications, au lieu d'un 403 qui faisait afficher
         * « Profil indisponible » pour un compte parfaitement actif.</p>
         *
         * <p>Vrai pour tout profil public, et pour son propre titulaire.</p>
         */
        boolean contentVisible,
        /**
         * T2-D 1.2. L'identifiant public, « @nom-du-partenaire ».
         *
         * <p>Champ AJOUTE en fin de record. {@code null} tant que le rattrapage
         * n'est pas passe : l'application retombe alors sur son calcul local
         * d'avant, donc aucune regression.</p>
         *
         * <p>Rendu MEME quand le contenu est ferme : l'identifiant est ce qui
         * permet d'atteindre le profil, au meme titre que le nom, l'avatar et le
         * badge -- la regle T2-A 1.3 les garde tous les trois.</p>
         */
        String username) {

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

    /** Conservee pour les appelants d'avant T2-A : le contenu est repute ouvert. */
    public static UserProfileSummaryResponse from(UserProfile p, boolean isFollowing, long followersCount,
            long followingCount, boolean certified) {
        return from(p, isFollowing, followersCount, followingCount, certified, true);
    }

    /**
     * L'identite publique complete (T2-A 1.3).
     *
     * <p>Quand le contenu n'est pas ouvert, la biographie n'est pas rendue : le
     * nom, l'avatar et le badge sont deja publics sous chaque contenu de ce
     * compte, la biographie ne l'est pas.</p>
     */
    public static UserProfileSummaryResponse from(UserProfile p, boolean isFollowing, long followersCount,
            long followingCount, boolean certified, boolean contentVisible) {
        return new UserProfileSummaryResponse(
                p.getId(),
                // L'identifiant de compte est la CLE DE CONTENU : il sert a demander
                // les publications de cet auteur. Fermer le contenu et continuer de
                // le rendre reviendrait a inviter l'application a une requete qui
                // sera refusee. Il est donc retire avec le reste.
                contentVisible ? p.getAuthUserId() : null,
                p.getDisplayName(),
                p.getAvatarUrl(),
                contentVisible ? p.getBio() : null,
                isFollowing,
                // Les compteurs d'abonnes et d'abonnements sont des statistiques du
                // profil, pas de son spectateur : contenu ferme, ils ne sortent pas.
                contentVisible ? followersCount : 0,
                contentVisible ? followingCount : 0,
                certified,
                contentVisible,
                p.getPublicHandle());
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
                false,
                true,
                p.getPublicHandle());
    }
}
