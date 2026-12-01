package com.yeyamo_mobile.api.admin_service.exception;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

import com.yeyamo_mobile.api.admin_service.dto.ErrorResponse;
import com.yeyamo_mobile.api.admin_service.dto.FieldErrorResponse;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApiException(ApiException exception, WebRequest request) {
        return ResponseEntity.status(exception.getStatus())
                .body(ErrorResponse.of(exception.getCode(), exception.getMessage(), List.of(), correlationId(request)));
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
     * Un refus d'autorisation est un <strong>403</strong>, jamais un 500.
     *
     * <p>Sans ce gestionnaire, {@code AccessDeniedException} tombait dans le
     * {@code @ExceptionHandler(Exception.class)} ci-dessous et sortait en
     * {@code 500 INTERNAL_ERROR}. Le cas se produisait reellement : la chaine de
     * filtres autorise {@code ADMIN}, {@code MODERATOR} et {@code SUPER_ADMIN}
     * ({@code SecurityConfig:39}), puis {@code @PreAuthorize} refuse le moderateur sur
     * la decision d'un dossier partenaire. Un compte legitime de la console recevait
     * donc une erreur serveur.</p>
     *
     * <p>Deux consequences, et les deux comptent : la console affichait « erreur
     * interne » au lieu de « acces refuse », et chaque tentative d'acces etait
     * journalisee comme une panne du service.</p>
     */
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(
            org.springframework.security.access.AccessDeniedException exception, WebRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ErrorResponse.of("ADMIN_ACCESS_DENIED",
                        "Votre role ne permet pas cette operation", List.of(), correlationId(request)));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception exception, WebRequest request) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ErrorResponse.of("INTERNAL_ERROR", "Une erreur interne est survenue", List.of(), correlationId(request)));
    }

    private String correlationId(WebRequest request) {
        String header = request.getHeader("X-Correlation-Id");
        return header == null || header.isBlank() ? null : header;
    }
}
