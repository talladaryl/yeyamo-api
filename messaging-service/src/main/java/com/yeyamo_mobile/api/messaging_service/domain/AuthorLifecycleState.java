package com.yeyamo_mobile.api.messaging_service.domain;

import java.time.Instant;

/**
 * Ce que messaging-service sait du cycle de vie d'un compte.
 *
 * <p>Meme forme que dans content-service, feed-service et interaction-service,
 * et volontairement duplique : les services n'ont pas de module commun pour
 * leur domaine. Toute evolution de la regle doit toucher les quatre.</p>
 */
public record AuthorLifecycleState(boolean masked, boolean erased, Instant lastEventAt) {

    public static final AuthorLifecycleState UNKNOWN = new AuthorLifecycleState(false, false, null);

    public boolean accepts(Instant occurredAt) {
        if (erased) return false;
        return occurredAt == null || lastEventAt == null || !occurredAt.isBefore(lastEventAt);
    }
}
