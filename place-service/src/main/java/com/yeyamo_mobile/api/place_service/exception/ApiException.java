package com.yeyamo_mobile.api.place_service.exception;

import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {

    private final String code;
    private final HttpStatus status;
    /**
     * Les champs mis en cause, quand l'erreur en designe (AP 2.2).
     *
     * <p>Vide par defaut : tous les appels existants gardent leur comportement.
     * Renseignee, elle permet a l'ecran d'ouvrir l'etape ou se trouve le champ
     * fautif au lieu de renvoyer la personne au debut du parcours.</p>
     */
    private final java.util.List<com.yeyamo_mobile.api.place_service.dto.FieldErrorResponse> details;

    public ApiException(String code, String message, HttpStatus status) {
        this(code, message, status, java.util.List.of());
    }

    public ApiException(String code, String message, HttpStatus status,
            java.util.List<com.yeyamo_mobile.api.place_service.dto.FieldErrorResponse> details) {
        super(message);
        this.code = code;
        this.status = status;
        this.details = details == null ? java.util.List.of() : java.util.List.copyOf(details);
    }

    /** Les champs mis en cause. Jamais {@code null}. */
    public java.util.List<com.yeyamo_mobile.api.place_service.dto.FieldErrorResponse> getDetails() {
        return details;
    }

    public String getCode() {
        return code;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
