package com.yeyamo_mobile.api.messaging_service.domain;

/**
 * Qui peut ecrire dans une conversation (C6c G3).
 *
 * <p>{@code ALL_MEMBERS} est la valeur par defaut et le comportement d'avant
 * cette phase : aucune conversation existante ne change. {@code ADMINS_ONLY} ne
 * vaut que pour un groupe -- une conversation directe n'a pas
 * d'administrateur.</p>
 */
public enum SendPolicy { ALL_MEMBERS, ADMINS_ONLY }
