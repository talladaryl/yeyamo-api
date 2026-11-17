package com.yeyamo_mobile.api.user_service.domain.model;

/**
 * Ce qu'un spectateur peut savoir du compte derriere un contenu.
 *
 * <p>Trois etats seulement, parce que c'est tout ce que le mobile a besoin de
 * distinguer : afficher le profil, afficher un repli neutre, ou afficher
 * « Compte supprime ». Rien ici ne revele pourquoi un profil est masque : un
 * compte en attente de suppression et un profil prive sont tous deux
 * {@code UNAVAILABLE}.</p>
 */
public enum AccountState {
    /** Profil visible : nom, avatar et lien vers le profil sont utilisables. */
    ACTIVE,
    /** Masque : prive, en attente de suppression, ou introuvable. */
    UNAVAILABLE,
    /** Efface definitivement. */
    DELETED;

    /** L'etat tel qu'un spectateur donne le percoit. */
    public static AccountState of(UserProfile profile, String viewerAuthUserId) {
        if (profile == null) return UNAVAILABLE;
        if (profile.getStatus() == ProfileStatus.DELETED) return DELETED;
        return profile.isVisibleTo(viewerAuthUserId) ? ACTIVE : UNAVAILABLE;
    }
}
