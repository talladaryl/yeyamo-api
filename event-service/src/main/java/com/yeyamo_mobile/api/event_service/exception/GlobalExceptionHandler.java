package com.yeyamo_mobile.api.event_service.exception;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

import com.yeyamo_mobile.api.event_service.dto.ErrorResponse;
import com.yeyamo_mobile.api.event_service.dto.FieldErrorResponse;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApiException(ApiException exception, WebRequest request) {
        return ResponseEntity.status(exception.getStatus())
                .body(ErrorResponse.of(exception.getCode(), exception.getMessage(), exception.getDetails(), correlationId(request)));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException exception, WebRequest request) {
        List<FieldErrorResponse> details = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldErrorResponse(error.getField(), error.getDefaultMessage()))
                .toList();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("VALIDATION_ERROR", "Donnees invalides", details, correlationId(request)));
    }

    /**
     * Un refus d'autorisation est un <strong>403</strong>, jamais un 500 (R2-024).
     *
     * <p>Sans ce gestionnaire, {@code AccessDeniedException} tombe dans le
     * {@code @ExceptionHandler(Exception.class)} ci-dessous. Deux consequences, et les
     * deux comptent : le client lit « erreur interne » la ou il devrait lire « acces
     * refuse », et chaque tentative d'acces non autorise est journalisee comme une
     * panne du service -- ce qui noie les vraies pannes.</p>
     *
     * <p>{@code AuthorizationDeniedException} de Spring Security 6.3+ etend
     * {@code AccessDeniedException} : ce seul gestionnaire couvre les deux.</p>
     */
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(
            org.springframework.security.access.AccessDeniedException exception, WebRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ErrorResponse.of("ACCESS_DENIED",
                        "Vous n'avez pas les droits requis pour cette operation", List.of(), correlationId(request)));
    }

    /**
     * Toute exception non prevue est JOURNALISEE avant d'etre rendue (G0.6 a).
     *
     * <p><strong>Le defaut.</strong> Ce gestionnaire attrapait, rendait 500, et
     * n'ecrivait rien. Cote serveur, une panne devenait un simple
     * {@code status=500} dans le journal d'acces, sans type, sans pile. C'est
     * exactement ce qu'a montre la recette du 30/12 sur {@code POST /places} :
     * « aucune exception journalisee, seulement status=500 ». Trois services
     * partageaient ce defaut : admin, event et place.</p>
     *
     * <p><strong>Ce qui est ecrit.</strong> Le type, le correlationId, la pile.
     * Jamais le corps de la requete, jamais un en-tete, jamais un parametre.</p>
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception exception, WebRequest request) {
        LOGGER.error("event=UNHANDLED_EXCEPTION type={} correlationId={}",
                exception.getClass().getName(), correlationId(request), exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ErrorResponse.of("INTERNAL_ERROR", "Une erreur interne est survenue", List.of(), correlationId(request)));
    }

    private String correlationId(WebRequest request) {
        String header = request.getHeader("X-Correlation-Id");
        return header == null || header.isBlank() ? null : header;
    }
}
