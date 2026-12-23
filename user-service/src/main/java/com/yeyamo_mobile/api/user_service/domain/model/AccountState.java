package com.yeyamo_mobile.api.user_service.domain.model;

/**
 * Ce qu'un spectateur peut savoir du compte derriere un contenu.
 *
 * <p>Trois etats seulement, parce que c'est tout ce que le mobile a besoin de
 * distinguer : afficher le profil, afficher un repli neutre, ou afficher
 * « Compte supprime ». Rien ici ne revele pourquoi un profil est masque : un
 * compte en attente de suppression et un compte bloque sont tous deux
 * {@code UNAVAILABLE}.</p>
 *
 * <p>T2-A 1.3 : un profil PRIVE n'est plus masque. Il reste nomme, avec son
 * avatar et son badge ; seul son contenu demeure ferme.</p>
 */
public enum AccountState {
    /** Profil visible : nom, avatar et lien vers le profil sont utilisables. */
    ACTIVE,
    /** Masque : en attente de suppression, bloque, ou introuvable. */
    UNAVAILABLE,
    /** Efface definitivement. */
    DELETED;

    /** L'etat tel qu'un spectateur donne le percoit, sans blocage connu. */
    public static AccountState of(UserProfile profile, String viewerAuthUserId) {
        return of(profile, viewerAuthUserId, false);
    }

    /**
     * L'etat tel qu'un spectateur donne le percoit (T2-A 1.3).
     *
     * <p>Trois raisons d'etre {@code UNAVAILABLE}, et trois seulement : le profil
     * n'existe pas, il est masque pendant le delai de suppression, ou un blocage
     * reel s'applique entre les deux comptes. <strong>Un profil simplement prive
     * n'en fait plus partie</strong> : il garde son nom, son avatar et son badge,
     * et c'est son contenu qui reste ferme.</p>
     *
     * @param blocked vrai si l'un des deux comptes bloque l'autre, dans un sens
     *   ou dans l'autre. Calcule par l'appelant, qui seul connait le spectateur,
     *   et toujours avec la meme regle -- celle de {@code BlockPolicy}.
     */
    public static AccountState of(UserProfile profile, String viewerAuthUserId, boolean blocked) {
        if (profile == null) return UNAVAILABLE;
        if (profile.getStatus() == ProfileStatus.DELETED) return DELETED;
        if (blocked) return UNAVAILABLE;
        return profile.isNamedTo(viewerAuthUserId) ? ACTIVE : UNAVAILABLE;
    }
}
