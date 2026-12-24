package com.yeyamo_mobile.api.user_service.handle;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Un ancien identifiant public, conserve pour que les liens aboutissent (T2-D 1.2).
 *
 * <p>Deux raisons, et la seconde est de securite : un lien partage il y a six
 * mois doit toujours mener au profil, et un ancien identifiant ne doit JAMAIS
 * pouvoir etre repris par un autre compte -- qui recevrait alors le trafic, les
 * mentions et la confiance de quelqu'un d'autre.</p>
 *
 * <p>Un alias n'expire pas. C'est un choix : le cout est une ligne par
 * changement d'identifiant, le risque de l'autre option est l'usurpation.</p>
 */
@Entity
@Table(name = "user_profile_handle_aliases")
public class HandleAliasEntity {
    @Id @Column(name = "handle", length = 30) private String handle;
    @Column(name = "auth_user_id", nullable = false, length = 120) private String authUserId;
    @Column(name = "replaced_at", nullable = false) private Instant replacedAt;

    protected HandleAliasEntity() {}

    public HandleAliasEntity(String handle, String authUserId, Instant replacedAt) {
        this.handle = handle;
        this.authUserId = authUserId;
        this.replacedAt = replacedAt;
    }

    public String getHandle() { return handle; }
    public String getAuthUserId() { return authUserId; }
    public Instant getReplacedAt() { return replacedAt; }
}
