package com.yeyamo_mobile.api.feed_service.domain.model;

import java.time.Instant;

/**
 * Ce que feed-service sait du cycle de vie d'un auteur.
 *
 * <p>Meme forme que {@code AuthorLifecycleState} de content-service, et
 * volontairement duplique : les deux services n'ont pas de module commun pour
 * leur domaine, et une bibliotheque partagee pour trois booleens couterait plus
 * qu'elle ne rapporte. Toute evolution de la regle doit toucher les deux.</p>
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
