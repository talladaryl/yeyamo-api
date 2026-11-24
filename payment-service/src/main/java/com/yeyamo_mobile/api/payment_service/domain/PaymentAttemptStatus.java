package com.yeyamo_mobile.api.payment_service.domain;

/**
 * L'etat d'une tentative de paiement chez l'agregateur.
 *
 * <p>Les etats terminaux sont {@code SUCCESS}, {@code FAILED}, {@code EXPIRED},
 * {@code MISMATCH} et {@code REFUND_REQUIRED} : depuis l'un d'eux, seul le
 * passage au remboursement est permis. {@code HOLD} et {@code INITIATED} ne
 * sont pas terminaux.</p>
 */
public enum PaymentAttemptStatus {
    /** Demande envoyee, operateur pas encore prononce. */
    INITIATED,

    /** Confirme par une relecture de statut, montant et devise verifies. */
    SUCCESS,

    /** Refuse par l'operateur, ou echoue. */
    FAILED,

    /**
     * Bloque pour conformite (AML) par l'agregateur.
     *
     * <p>C'est l'etat que le prompt de cloture nomme {@code PROVIDER_HOLD}. Le
     * nom d'origine est conserve : il est deja ecrit en base. <strong>N'expire
     * jamais</strong> — une enquete humaine le denoue.</p>
     */
    HOLD,

    /**
     * L'agregateur annonce un succes, mais pas le meme paiement.
     *
     * <p>Montant, devise ou reference ne correspondent pas a ce qui est
     * enregistre. Aucun evenement de succes n'est publie : il faut regarder.</p>
     */
    MISMATCH,

    /**
     * Trente minutes apres l'initiation, toujours rien de definitif.
     *
     * <p>L'operateur abandonne de lui-meme au bout de dix minutes : au-dela de
     * trente, plus rien n'arrivera. L'evenement d'echec part, ce qui libere la
     * place.</p>
     */
    EXPIRED,

    /**
     * L'argent est pris, mais le service n'est plus garanti.
     *
     * <p>Un succes arrive apres {@code EXPIRED}, ou apres qu'une place a ete
     * rendue. Remboursement <strong>manuel</strong> en V1.</p>
     */
    REFUND_REQUIRED;

    /** Vrai pour les etats qu'on ne quitte que pour un remboursement. */
    public boolean isTerminal() {
        return this == SUCCESS || this == FAILED || this == EXPIRED
                || this == MISMATCH || this == REFUND_REQUIRED;
    }
}
