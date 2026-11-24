package com.yeyamo_mobile.api.event_service.models;

import java.time.Instant;

/**
 * Ce qu'event-service sait du cycle de vie d'un compte.
 *
 * <p>Meme forme que dans content-service, feed-service, interaction-service et
 * messaging-service, et volontairement duplique : les services n'ont pas de
 * module commun pour leur domaine. Toute evolution de la regle doit toucher les
 * cinq.</p>
 */
public record AccountLifecycleState(boolean masked, boolean erased, Instant lastEventAt) {

    public static final AccountLifecycleState UNKNOWN = new AccountLifecycleState(false, false, null);

    public boolean accepts(Instant occurredAt) {
        if (erased) return false;
        return occurredAt == null || lastEventAt == null || !occurredAt.isBefore(lastEventAt);
    }
}
