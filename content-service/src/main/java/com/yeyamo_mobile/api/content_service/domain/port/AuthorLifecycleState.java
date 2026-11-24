package com.yeyamo_mobile.api.content_service.domain.port;

import java.time.Instant;

/**
 * Ce que content-service sait du cycle de vie d'un auteur.
 *
 * @param masked      son contenu est-il actuellement invisible
 * @param erased      user.deleted a-t-il deja ete applique (etat absorbant)
 * @param lastEventAt date du dernier evenement de cycle applique, ou null
 */
public record AuthorLifecycleState(boolean masked, boolean erased, Instant lastEventAt) {

    public static final AuthorLifecycleState UNKNOWN = new AuthorLifecycleState(false, false, null);

    /**
     * Cet evenement doit-il etre applique ?
     *
     * <p>Deux refus : un auteur efface est absorbant, et un evenement anterieur
     * au dernier applique est ignore. Une date nulle est acceptee, pour qu'un
     * producteur qui n'envoie pas {@code occurredAt} garde l'ancien
     * comportement.</p>
     */
    public boolean accepts(Instant occurredAt) {
        if (erased) return false;
        return occurredAt == null || lastEventAt == null || !occurredAt.isBefore(lastEventAt);
    }
}
