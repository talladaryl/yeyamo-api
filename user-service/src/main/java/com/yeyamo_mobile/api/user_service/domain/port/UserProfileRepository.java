package com.yeyamo_mobile.api.user_service.domain.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import com.yeyamo_mobile.api.user_service.domain.model.UserProfile;

public interface UserProfileRepository {
    UserProfile save(UserProfile profile);
    Optional<UserProfile> findById(UUID id);
    Optional<UserProfile> findByAuthUserId(String authUserId);
    boolean existsByAuthUserId(String authUserId);
    Page<UserProfile> searchPublic(String query, Pageable pageable);
    List<UserProfile> findByIdIn(List<UUID> ids);
    List<UserProfile> findByAuthUserIdIn(List<String> authUserIds);
    List<String> findInactiveAuthUserIds(Instant before, int limit);

    /**
     * Note l'activite de ce compte sans reecrire son profil (T2-A 7.2).
     *
     * <p>Une mise a jour TECHNIQUE : elle ne touche que les colonnes d'activite,
     * n'incremente pas la version, et ne peut donc ni echouer sur un conflit ni
     * ecraser un champ modifie ailleurs.</p>
     *
     * @param throttleSeconds la frequence maximale, appliquee EN BASE : un appel
     *   plus rapproche que cela n'ecrit rien et rend {@code false}.
     * @return vrai si l'activite a ete notee.
     */
    boolean touchActivity(String authUserId, boolean login, Instant now, long throttleSeconds);
}
