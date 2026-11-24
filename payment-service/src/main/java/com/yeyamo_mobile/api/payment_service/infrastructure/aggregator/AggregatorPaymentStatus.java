package com.yeyamo_mobile.api.payment_service.infrastructure.aggregator;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Ce que l'agregateur dit d'un paiement, relu a la source.
 *
 * <p>Le webhook n'est <strong>jamais</strong> la source de verite : son corps
 * n'est pas decrit par la documentation et arrive par un canal public. Seule
 * cette relecture, authentifiee, decide d'un changement d'etat.</p>
 */
public record AggregatorPaymentStatus(
        State state,
        String reference,
        BigDecimal amount,
        String currency,
        BigDecimal fee,
        BigDecimal netAmount) {

    /**
     * Les cinq etats documentes, plus {@code UNKNOWN}.
     *
     * <p>{@code UNKNOWN} n'est pas un etat de l'agregateur : c'est l'aveu que
     * nous n'avons pas pu lire le sien — champ absent, valeur inattendue,
     * limite de debit, panne. Il ne produit <strong>aucun</strong> changement
     * d'etat : la reconciliation repassera.</p>
     */
    public enum State {
        PENDING,
        SUCCESS,
        FAILED,
        HOLD,
        REFUNDED,
        UNKNOWN;

        /**
         * Lit une valeur de statut, sans rien deviner.
         *
         * @return l'etat correspondant, ou {@code UNKNOWN} pour tout le reste
         */
        public static State parse(String raw) {
            if (raw == null || raw.isBlank()) return UNKNOWN;
            String normalized = raw.trim().toUpperCase(Locale.ROOT);
            for (State candidate : values()) {
                if (candidate != UNKNOWN && candidate.name().equals(normalized)) return candidate;
            }
            return UNKNOWN;
        }
    }

    /** Le resultat quand la lecture n'a rien donne d'exploitable. */
    public static AggregatorPaymentStatus unknown(String reference) {
        return new AggregatorPaymentStatus(State.UNKNOWN, reference, null, null, null, null);
    }

    /** Vrai quand cet etat n'autorise aucune decision. */
    public boolean isUnreadable() {
        return state == State.UNKNOWN;
    }
}
