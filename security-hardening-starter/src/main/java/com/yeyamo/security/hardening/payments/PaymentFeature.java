package com.yeyamo.security.hardening.payments;

import org.springframework.http.HttpStatus;

/**
 * Ce qu'une route demande au module de paiement, et donc comment la refuser.
 *
 * <p>Deux valeurs et non une, parce que les deux situations ne se repondent pas de la meme
 * facon cote client. Une offre se reserve <strong>sans acompte</strong> : le parcours
 * continue, il change de forme — d'ou un {@code 409 Conflict}, qui dit « pas dans cet etat
 * la ». Un billet payant ne se vend <strong>pas du tout</strong> : la demande elle-meme est
 * irrecevable — d'ou un {@code 422 Unprocessable Entity}.</p>
 *
 * <p>Rendre les deux en {@code 409} obligerait le mobile a lire le code pour savoir s'il
 * peut proposer autre chose. Le statut porte deja l'information.</p>
 */
public enum PaymentFeature {

    /**
     * Encaissement par l'agregateur : acompte d'offre, commande d'oeuvre, remboursement.
     *
     * <p>{@code 409 PAYMENTS_DISABLED}. Le client peut souvent continuer autrement —
     * reserver sans acompte, regler sur place.</p>
     */
    CASH_IN("PAYMENTS_DISABLED", HttpStatus.CONFLICT,
            "Le paiement en ligne n'est pas ouvert. Reservez sans acompte : le reglement se fait sur place."),

    /**
     * Vente d'un billet payant.
     *
     * <p>{@code 422 PAID_TICKETS_DISABLED}. Aucun parcours de remplacement : la V1 ne vend
     * que des billets gratuits, avec le plafond existant de 10 par compte et par
     * evenement.</p>
     */
    // UNPROCESSABLE_CONTENT, et non UNPROCESSABLE_ENTITY : meme code 422, mais la
    // seconde est depreciee depuis Spring 7. Le reste du depot emploie encore l'ancien
    // nom (booking-service/ApiExceptionHandler.java:28) ; ce n'est pas a ce lot de
    // renommer 40 modules, mais il n'y a pas de raison d'ajouter une occurrence de plus.
    PAID_TICKET("PAID_TICKETS_DISABLED", HttpStatus.UNPROCESSABLE_CONTENT,
            "Les billets payants ne sont pas en vente. Les billets gratuits restent disponibles.");

    private final String code;
    private final HttpStatus status;
    private final String message;

    PaymentFeature(String code, HttpStatus status, String message) {
        this.code = code;
        this.status = status;
        this.message = message;
    }

    public String code() {
        return code;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }
}
