package com.yeyamo_mobile.api.commerce_service.partner;

import java.time.Instant;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Rend le refus de statut sous la meme forme que les autres erreurs du service :
 * un code, un message et {@code details.status}.
 */
@RestControllerAdvice
public class PartnerStatusExceptionHandler {

    @ExceptionHandler(PartnerStatusException.class)
    ResponseEntity<Problem> refused(PartnerStatusException exception) {
        return ResponseEntity.status(exception.getStatus())
                .body(new Problem(exception.getCode(), exception.getMessage(), exception.getDetails(), Instant.now()));
    }

    public record Problem(String code, String detail, Map<String, Object> details, Instant timestamp) {}
}
