package com.yeyamo_mobile.api.interaction_service.domain.model;

import java.time.Instant;

/**
 * Ce qu'interaction-service sait du cycle de vie d'un auteur.
 *
 * <p>Meme forme que dans content-service et feed-service, et volontairement
 * duplique : les services n'ont pas de module commun pour leur domaine. Toute
 * evolution de la regle doit toucher les trois.</p>
 *
 * @param masked      son contenu est-il actuellement invisible
 * @param erased      user.deleted a-t-il deja ete applique (etat absorbant)
 * @param lastEventAt date du dernier evenement de cycle applique, ou null
 */
public record AuthorLifecycleState(boolean masked, boolean erased, Instant lastEventAt) {

    public static final AuthorLifecycleState UNKNOWN = new AuthorLifecycleState(false, false, null);

    public boolean accepts(Instant occurredAt) {
        if (erased) return false;
        return occurredAt == null || lastEventAt == null || !occurredAt.isBefore(lastEventAt);
    }
}
