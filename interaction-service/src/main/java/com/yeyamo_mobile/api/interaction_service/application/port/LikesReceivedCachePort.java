package com.yeyamo_mobile.api.interaction_service.application.port;

import java.util.Optional;

/**
 * Le cache du total des « j'aime » recus par un compte (P4).
 *
 * <p>Un port a part, et non une methode de plus sur
 * {@link InteractionCachePort} : celui-la est indexe par PUBLICATION et porte
 * trois compteurs ; celui-ci est indexe par COMPTE et porte un seul nombre. Les
 * melanger obligerait chaque implementation a traiter deux formes de cle.</p>
 */
public interface LikesReceivedCachePort {

    /** Le total deja calcule, s'il est encore en cache. */
    Optional<Long> get(String authorId);

    /** Garde le total, avec le delai d'expiration du service. */
    void put(String authorId, long total);

    /** Efface le total : un j'aime vient d'etre pose ou retire sur une de ses publications. */
    void evict(String authorId);
}
