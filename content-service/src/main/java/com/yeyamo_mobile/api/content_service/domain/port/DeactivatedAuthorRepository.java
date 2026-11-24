package com.yeyamo_mobile.api.content_service.domain.port;

import java.time.Instant;

/**
 * Les auteurs dont le compte est desactive ou efface.
 *
 * <p>Le domaine n'a pas besoin de savoir pourquoi : le contenu d'un auteur
 * masque est invisible, point. La raison — suppression demandee — appartient a
 * auth-service.</p>
 */
public interface DeactivatedAuthorRepository {

    /** L'etat connu, ou {@link AuthorLifecycleState#UNKNOWN}. */
    AuthorLifecycleState state(String authorId);

    /** Ecrit l'etat. Rejouable : la cle est l'identifiant de l'auteur. */
    void save(String authorId, boolean masked, boolean erased, Instant lastEventAt);

    boolean isDeactivated(String authorId);
}
