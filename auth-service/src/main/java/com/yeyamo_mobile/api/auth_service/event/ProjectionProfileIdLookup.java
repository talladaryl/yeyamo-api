package com.yeyamo_mobile.api.auth_service.event;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.auth_service.repository.AdminUserProfileProjectionRepository;

/**
 * Le profil social d'un compte, lu dans la projection deja entretenue par
 * {@link UserProfileProjectionConsumer}.
 *
 * <p>Rend {@code null} quand le profil n'a pas encore ete projete : les
 * evenements de suppression omettent alors {@code profileId}, et les
 * consommateurs se rabattent sur {@code authUserId}, qui est de toute facon la
 * cle des contenus.</p>
 */
@Component
public class ProjectionProfileIdLookup implements AuthEventOutbox.ProfileIdLookup {

    private final AdminUserProfileProjectionRepository projections;

    public ProjectionProfileIdLookup(AdminUserProfileProjectionRepository projections) {
        this.projections = projections;
    }

    @Override
    public UUID profileIdOf(String authUserId) {
        try {
            return projections.findByAuthUserIdIn(java.util.List.of(Long.valueOf(authUserId))).stream()
                    .findFirst()
                    .map(com.yeyamo_mobile.api.auth_service.models.AdminUserProfileProjection::getProfileId)
                    .orElse(null);
        } catch (RuntimeException exception) {
            // Un identifiant qui n'est pas un entier, ou une projection
            // indisponible : l'evenement part sans profileId plutot que de
            // bloquer la suppression du compte.
            return null;
        }
    }
}
