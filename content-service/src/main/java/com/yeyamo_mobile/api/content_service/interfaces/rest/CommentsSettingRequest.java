package com.yeyamo_mobile.api.content_service.interfaces.rest;
import jakarta.validation.constraints.NotNull;
/**
 * L'etat demande pour les commentaires d'une publication (C6c X3).
 *
 * <p>Un etat demande et non une bascule : deux appareils peuvent envoyer la
 * demande en meme temps, et « inverse ce qui est la » donnerait alors un
 * resultat qui depend de l'ordre d'arrivee. {@code enabled} dit ce que l'auteur
 * veut, donc rejouer l'appel est sans effet.</p>
 */
public record CommentsSettingRequest(@NotNull Boolean enabled){}
