package com.yeyamo_mobile.api.interaction_service.domain.port;

import java.time.Instant;

import com.yeyamo_mobile.api.interaction_service.domain.model.AuthorLifecycleState;

/** Le cycle de vie des comptes, vu d'interaction-service. */
public interface AuthorLifecycleRepository {

    AuthorLifecycleState state(String authorId);

    /** Ecrit l'etat. Rejouable : la cle est l'identifiant de l'auteur. */
    void save(String authorId, boolean masked, boolean erased, Instant lastEventAt);
}
