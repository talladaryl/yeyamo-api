package com.yeyamo_mobile.api.content_service.infrastructure.persistence;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * L'etat du cycle de vie d'un auteur (migrations V11 et V12).
 *
 * <p>La table garde son nom historique, mais la ligne ne signifie plus
 * « auteur masque » : elle signifie « cet auteur a connu au moins un evenement
 * de cycle de vie ». C'est {@code masked} qui dit si son contenu est cache, et
 * {@code lastEventAt} qui permet d'ecarter un evenement arrive en retard.</p>
 */
@Entity
@Table(name = "content_deactivated_authors")
public class DeactivatedAuthorEntity {

    @Id
    @Column(name = "author_id", length = 100)
    private String authorId;

    @Column(name = "deactivated_at", nullable = false)
    private Instant deactivatedAt;

    /** Vrai quand le contenu de cet auteur est actuellement invisible. */
    @Column(nullable = false)
    private boolean masked;

    /** Vrai des que user.deleted a ete applique. Absorbant. */
    @Column(nullable = false)
    private boolean erased;

    /** Date du dernier evenement de cycle applique. */
    @Column(name = "last_event_at")
    private Instant lastEventAt;

    protected DeactivatedAuthorEntity() {
    }

    public DeactivatedAuthorEntity(String authorId, boolean masked, boolean erased, Instant lastEventAt) {
        this.authorId = authorId;
        this.deactivatedAt = Instant.now();
        this.masked = masked;
        this.erased = erased;
        this.lastEventAt = lastEventAt;
    }

    public String getAuthorId() {
        return authorId;
    }

    public Instant getDeactivatedAt() {
        return deactivatedAt;
    }

    public boolean isMasked() {
        return masked;
    }

    public void setMasked(boolean value) {
        this.masked = value;
    }

    public boolean isErased() {
        return erased;
    }

    public void setErased(boolean value) {
        this.erased = value;
    }

    public Instant getLastEventAt() {
        return lastEventAt;
    }

    public void setLastEventAt(Instant value) {
        this.lastEventAt = value;
    }
}
