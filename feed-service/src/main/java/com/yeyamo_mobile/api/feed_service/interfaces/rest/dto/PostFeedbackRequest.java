package com.yeyamo_mobile.api.feed_service.interfaces.rest.dto;

import com.yeyamo_mobile.api.feed_service.domain.model.PostFeedbackSignal;

import jakarta.validation.constraints.NotNull;

/**
 * Corps de PUT /api/v1/feed/posts/{postId}/feedback.
 *
 * <p>PUT, et non POST : l'avis est un etat unique par couple (porteur,
 * publication), et renvoyer le meme corps deux fois doit donner le meme
 * resultat.</p>
 */
public record PostFeedbackRequest(@NotNull PostFeedbackSignal signal) {
}
