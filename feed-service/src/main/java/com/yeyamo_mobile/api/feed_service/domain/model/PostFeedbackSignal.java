package com.yeyamo_mobile.api.feed_service.domain.model;

/**
 * Ce que le porteur dit d'une publication.
 *
 * <p>{@code NOT_INTERESTED} retire la publication des deux audiences, pour ce
 * porteur seulement. {@code INTERESTED} ne retire rien : il augmente l'affinite
 * du porteur pour l'auteur, par le meme mecanisme que les signaux
 * d'interaction ({@code feed_signals}).</p>
 */
public enum PostFeedbackSignal {
    INTERESTED,
    NOT_INTERESTED
}
