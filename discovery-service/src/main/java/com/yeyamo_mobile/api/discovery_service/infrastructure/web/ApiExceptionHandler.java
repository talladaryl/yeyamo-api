package com.yeyamo_mobile.api.discovery_service.infrastructure.web;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import com.yeyamo_mobile.api.discovery_service.application.geo.GeoLimitReachedException;
import com.yeyamo_mobile.api.discovery_service.infrastructure.maps.ExternalMapsException;
@RestControllerAdvice public class ApiExceptionHandler {
    /** The address-search budget is exhausted: the caller may retry later, nothing is broken. */
    @ExceptionHandler(GeoLimitReachedException.class)
    ResponseEntity<Map<String,Object>> geoLimit(GeoLimitReachedException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("timestamp",Instant.now(),
                "status",429,"code","GEO_LIMIT_REACHED","message",e.getMessage()));
    }
    @ExceptionHandler({IllegalArgumentException.class,MethodArgumentNotValidException.class})
    ResponseEntity<Map<String,Object>> badRequest(Exception e) { return ResponseEntity.badRequest().body(Map.of("timestamp",Instant.now(),"status",400,"code","INVALID_REQUEST","message",e.getMessage())); }
    /**
     * Les pannes du fournisseur de cartes, rendues telles que l'appelant peut les lire.
     *
     * <p>C7 E3. Cette methode declarait un parametre
     * {@code @RequestHeader("X-Correlation-Id") String} : Spring ne sait pas
     * resoudre un argument de requete sur une methode {@code @ExceptionHandler},
     * et levait « Could not resolve parameter [1] ... No suitable resolver ». Le
     * gestionnaire tombait donc lui-meme en erreur, et un refus propre de Google
     * -- facturation fermee, 403 attendu -- ressortait en 500 cote mobile.</p>
     *
     * <p>L'identifiant de correlation vient maintenant du MDC, ou
     * {@code SecurityHardeningFilter} le place pour toute la requete. Le corps de
     * la reponse est inchange, champ pour champ.</p>
     */
    @ExceptionHandler(ExternalMapsException.class)
    ResponseEntity<Map<String,Object>> maps(ExternalMapsException e) {
        Map<String,Object> body = new java.util.LinkedHashMap<>();
        body.put("timestamp", Instant.now());
        body.put("status", e.status().value());
        body.put("code", e.code());
        body.put("message", e.getMessage());
        String correlationId = org.slf4j.MDC.get("correlationId");
        if (correlationId != null) body.put("correlationId", correlationId);
        return ResponseEntity.status(e.status()).body(body);
    }
}
