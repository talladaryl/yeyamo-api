package com.yeyamo_mobile.api.content_service.domain.port;

/**
 * Les auteurs dont le compte est desactive.
 *
 * <p>Le domaine n'a pas besoin de savoir pourquoi : une publication d'un auteur
 * desactive est invisible, point. La raison — suppression demandee — appartient
 * a auth-service.</p>
 */
public interface DeactivatedAuthorRepository {
    void deactivate(String authorId);

    void reactivate(String authorId);

    boolean isDeactivated(String authorId);
}
