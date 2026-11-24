package com.yeyamo_mobile.api.commerce_service.partner;

import java.util.Map;

import org.springframework.http.HttpStatus;

/**
 * Un refus fonde sur le statut du partenaire. Porte son propre statut HTTP et le
 * statut constate, que le client affiche.
 */
public class PartnerStatusException extends RuntimeException {
    private final String code;
    private final HttpStatus status;
    private final Map<String, Object> details;

    public PartnerStatusException(String code, String message, HttpStatus status, Map<String, Object> details) {
        super(message);
        this.code = code;
        this.status = status;
        this.details = details;
    }

    public String getCode() { return code; }
    public HttpStatus getStatus() { return status; }
    public Map<String, Object> getDetails() { return details; }
}
