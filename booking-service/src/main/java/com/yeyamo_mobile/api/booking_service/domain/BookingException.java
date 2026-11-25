package com.yeyamo_mobile.api.booking_service.domain;

import java.util.Map;

/**
 * Un refus métier, avec son code.
 *
 * <p>Deux ajouts de P5, tous deux facultatifs, pour que les refus nouveaux disent
 * exactement ce qu'il faut sans toucher aux anciens :</p>
 * <ul>
 *   <li>{@code status} : le code HTTP voulu. À zéro, la correspondance historique de
 *       {@code ApiExceptionHandler} s'applique, inchangée ;</li>
 *   <li>{@code details} : ce que l'écran doit pouvoir pointer — les champs verrouillés
 *       après la première réservation, ou ce qui manque avant publication. Sans cela,
 *       l'application saurait qu'elle a échoué sans savoir où.</li>
 * </ul>
 */
public class BookingException extends RuntimeException {

    private final String code;
    private final int status;
    private final Map<String, Object> details;

    public BookingException(String code, String message) {
        this(code, message, 0, null);
    }

    public BookingException(String code, String message, int status) {
        this(code, message, status, null);
    }

    public BookingException(String code, String message, int status, Map<String, Object> details) {
        super(message);
        this.code = code;
        this.status = status;
        this.details = details;
    }

    public String code() {
        return code;
    }

    /** Zéro quand l'appelant laisse le gestionnaire décider. */
    public int status() {
        return status;
    }

    /** Jamais nul : une carte vide vaut mieux qu'une garde chez chaque appelant. */
    public Map<String, Object> details() {
        return details == null ? Map.of() : details;
    }
}
