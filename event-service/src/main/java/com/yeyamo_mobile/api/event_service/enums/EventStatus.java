package com.yeyamo_mobile.api.event_service.enums;

/**
 * Les statuts d'une activite -- sortie ou evenement.
 *
 * <p><strong>T2-C 1.3.</strong> {@code PENDING} et {@code PENDING_REVIEW}
 * designaient la MEME idee : une activite en attente de moderation. Deux valeurs
 * pour une idee obligent chaque lecture a ecrire {@code case PENDING,
 * PENDING_REVIEW}, et tout oubli de l'une des deux est un defaut silencieux.
 * {@code PENDING_REVIEW} est desormais le seul statut ECRIT ; {@code PENDING}
 * reste declare comme ALIAS DE LECTURE, pour que les anciens messages Kafka et
 * tout enregistrement residuel restent deserialisables. La migration
 * {@code V16__merge_pending_review_status.sql} convertit les lignes existantes.</p>
 */
public enum EventStatus {
    DRAFT,
    /**
     * @deprecated T2-C 1.3 : alias de lecture seulement. Aucun chemin d'ecriture
     *             ne pose plus cette valeur ; utiliser {@link #PENDING_REVIEW}.
     *             Elle n'est pas supprimee pour que
     *             {@code EventStatus.valueOf("PENDING")} continue de fonctionner
     *             sur un ancien message Kafka.
     */
    @Deprecated
    PENDING,
    PENDING_REVIEW,
    PUBLISHED,
    SUSPENDED,
    REJECTED,
    ARCHIVED,
    CANCELLED,
    COMPLETED;

    /**
     * Le statut canonique : {@code PENDING} devient {@code PENDING_REVIEW}.
     *
     * <p>A appeler sur tout statut venu de l'exterieur -- un message Kafka, une
     * requete d'administration -- avant de l'ecrire. Les statuts deja canoniques
     * sont rendus inchanges.</p>
     */
    public EventStatus canonical() {
        return this == PENDING ? PENDING_REVIEW : this;
    }

    /** Vrai pour une activite en attente de moderation, quel que soit l'alias lu. */
    public boolean isAwaitingReview() {
        return this == PENDING || this == PENDING_REVIEW;
    }
}
