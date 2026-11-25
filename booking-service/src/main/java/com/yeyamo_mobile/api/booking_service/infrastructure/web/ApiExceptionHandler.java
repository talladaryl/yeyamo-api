package com.yeyamo_mobile.api.booking_service.infrastructure.web;

import java.time.Instant;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import com.yeyamo_mobile.api.booking_service.domain.BookingException;

@RestControllerAdvice
public class ApiExceptionHandler {

    /**
     * Les codes de P5 qui ne tombent pas dans la correspondance historique.
     *
     * <p>La chaine de {@code booking} ci-dessous se terminait par
     * &laquo; tout le reste est un 409 &raquo;. C'etait vrai des refus qui existaient
     * alors ; un refus de saisie (400) ou une dependance muette (503) n'en est pas un.
     * Les anciens codes gardent exactement leur statut.</p>
     */
    private static final Map<String, HttpStatus> P5_STATUSES = Map.ofEntries(
            Map.entry("OFFER_PLACE_CONFLICT", HttpStatus.BAD_REQUEST),
            Map.entry("OFFER_PLACE_REQUIRED", HttpStatus.BAD_REQUEST),
            Map.entry("OFFER_TITLE_INVALID", HttpStatus.BAD_REQUEST),
            Map.entry("OFFER_DESCRIPTION_TOO_LONG", HttpStatus.BAD_REQUEST),
            Map.entry("OFFER_PARTY_SIZE_INVALID", HttpStatus.BAD_REQUEST),
            Map.entry("OFFER_LATE_TOLERANCE_INVALID", HttpStatus.BAD_REQUEST),
            Map.entry("OFFER_MEDIA_INVALID", HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry("OFFER_MEDIA_TOO_MANY", HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry("OFFER_PLACE_INVALID", HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry("OFFER_PRICE_TOO_LOW", HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry("OFFER_DEPOSIT_RATE_INVALID", HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry("OFFER_PUBLISH_REQUIREMENTS_MISSING", HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry("SLOT_RECURRENCE_TOO_LONG", HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry("SLOT_RECURRENCE_TOO_MANY", HttpStatus.UNPROCESSABLE_ENTITY),
            Map.entry("SLOT_CANCEL_ADMIN_ONLY", HttpStatus.FORBIDDEN),
            Map.entry("DEPENDENCY_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE));

    @ExceptionHandler(BookingException.class)
    ResponseEntity<Problem> booking(BookingException e) {
        HttpStatus status;
        if (e.status() > 0) {
            // Le refus a choisi son statut lui-meme.
            status = HttpStatus.valueOf(e.status());
        } else if (P5_STATUSES.containsKey(e.code())) {
            status = P5_STATUSES.get(e.code());
        } else if (e.code().contains("FORBIDDEN")) {
            status = HttpStatus.FORBIDDEN;
        } else if ("TOKEN_REFRESH_REQUIRED".equals(e.code())) {
            status = HttpStatus.UNAUTHORIZED;
        } else if (e.code().contains("NOT_FOUND")) {
            status = HttpStatus.NOT_FOUND;
        } else if ("INVALID_PLACE".equals(e.code())) {
            status = HttpStatus.UNPROCESSABLE_ENTITY;
        } else {
            status = HttpStatus.CONFLICT;
        }
        return ResponseEntity.status(status)
                .body(new Problem(e.code(), e.getMessage(), Instant.now(), e.details()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<Problem> missing(Exception e) {
        return response(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", e.getMessage());
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    ResponseEntity<Problem> bad(Exception e) {
        return response(HttpStatus.BAD_REQUEST, "BOOKING_INVALID", e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Problem> validation(MethodArgumentNotValidException e) {
        String d = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(f -> f.getField() + " " + f.getDefaultMessage())
                .orElse("Invalid request");
        return response(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", d);
    }

    private ResponseEntity<Problem> response(HttpStatus s, String c, String d) {
        return ResponseEntity.status(s).body(new Problem(c, d, Instant.now(), Map.of()));
    }

    /**
     * {@code details} porte ce que l'ecran doit pointer : {@code fields} pour un champ
     * verrouille, {@code missing} pour ce qui manque avant publication. Vide par
     * defaut, jamais absent : le client n'a pas a tester sa presence.
     */
    record Problem(String code, String detail, Instant timestamp, Map<String, Object> details) {}
}
