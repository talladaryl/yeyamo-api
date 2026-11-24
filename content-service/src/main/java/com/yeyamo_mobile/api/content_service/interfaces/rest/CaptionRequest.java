package com.yeyamo_mobile.api.content_service.interfaces.rest;

/**
 * Corps de PATCH /api/v1/posts/{postId}.
 *
 * <p>Aucune contrainte bean-validation sur la longueur : le service repond
 * CAPTION_TOO_LONG, que le mobile sait traduire, la ou {@code @Size} aurait
 * repondu VALIDATION_ERROR. Une legende nulle ou vide est acceptee : c'est la
 * facon de retirer le texte d'une publication qui porte au moins un media. Sur
 * une publication sans media, le service repond INVALID_POST_OPERATION.</p>
 */
public record CaptionRequest(String caption) {
}
