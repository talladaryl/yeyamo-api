package com.yeyamo_mobile.api.messaging_service.infrastructure.web;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import com.yeyamo_mobile.api.messaging_service.domain.MessagingException;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(MessagingException.class)
    ResponseEntity<Map<String, Object>> messaging(MessagingException e) {
        HttpStatus status = switch (e.getCode()) {
            case "CONVERSATION_NOT_FOUND", "MESSAGE_NOT_FOUND", "PARTNER_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "FORBIDDEN" -> HttpStatus.FORBIDDEN;
            // C6c G4. La fenetre de soixante secondes est une regle de DROIT dans le
            // temps : 403, comme le demande la phase, et non 409 -- le mobile grise
            // l'option et affiche « Le délai de 60 secondes est dépassé. ».
            case "EDIT_WINDOW_EXPIRED", "DELETE_WINDOW_EXPIRED" -> HttpStatus.FORBIDDEN;
            case "DIRECT_MEMBERS_IMMUTABLE", "OWNER_CANNOT_LEAVE", "OWNER_CANNOT_BE_REMOVED", "SELF_CONVERSATION_FORBIDDEN" -> HttpStatus.CONFLICT;
            // C6c G2 et G3. Deux refus de DROIT, pas des requetes mal formees :
            // un compte bloque dans ce groupe, et une conversation ou seuls les
            // administrateurs ecrivent. Le mobile doit pouvoir les dire tels quels.
            case "MEMBER_BLOCKED_IN_CONVERSATION", "SEND_RESTRICTED" -> HttpStatus.FORBIDDEN;
            // T2-A 2.2. Un blocage ENTRE COMPTES, distinct du blocage dans un groupe :
            // un refus de DROIT, avec un texte neutre qui ne dit jamais qui a bloque.
            case "MESSAGING_BLOCKED" -> HttpStatus.FORBIDDEN;
            // C6c G4. Trois epingles deja posees : c'est l'etat courant qui refuse.
            case "PIN_LIMIT_REACHED" -> HttpStatus.CONFLICT;
            // T2-C 1.2. Un echec d'infrastructure sur le groupe d'une sortie n'est ni
            // un refus de droit ni une absence : 503, jamais 500 ni 403.
            case "PARTNER_SERVICE_UNAVAILABLE", "PARTNER_RESOLUTION_FAILED", "BLOCKS_UNAVAILABLE", "HIDE_UNAVAILABLE",
                    "GROUP_UNAVAILABLE" -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.BAD_REQUEST;
        };
        return response(status, e.getCode(), e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, Object>> validation(MethodArgumentNotValidException e) {
        return response(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                e.getBindingResult().getFieldErrors().stream()
                        .map(x -> x.getField() + ": " + x.getDefaultMessage()).toList().toString());
    }

    private ResponseEntity<Map<String, Object>> response(HttpStatus s, String code, String message) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("timestamp", Instant.now());
        b.put("status", s.value());
        b.put("code", code);
        b.put("message", message);
        return ResponseEntity.status(s).body(b);
    }
}
