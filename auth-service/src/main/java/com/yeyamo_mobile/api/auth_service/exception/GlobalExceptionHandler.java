package com.yeyamo_mobile.api.auth_service.exception;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.bind.MethodArgumentNotValidException;

import com.yeyamo_mobile.api.auth_service.dto.ErrorResponse;
import com.yeyamo_mobile.api.auth_service.dto.FieldErrorResponse;
import com.yeyamo_mobile.api.auth_service.dto.InvalidDeletionCodeErrorResponse;
import com.yeyamo_mobile.api.auth_service.dto.PendingDeletionErrorResponse;
import com.yeyamo_mobile.api.auth_service.service.AccountDeletionService;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApiException(ApiException exception, WebRequest request) {
        return ResponseEntity.status(exception.getStatus())
                .body(ErrorResponse.of(exception.getCode(), exception.getMessage(), List.of(), correlationId(request)));
    }

    /**
     * Identifiants valides, compte en attente de suppression.
     *
     * <p>Le corps garde les cinq champs standard et y ajoute l'echeance et le
     * jeton de reactivation, pour que le mobile puisse proposer d'annuler sans
     * redemander le mot de passe. Declare avant
     * {@link #handleApiException} par le type : Spring choisit toujours le
     * gestionnaire le plus specifique.</p>
     */
    @ExceptionHandler(PendingDeletionException.class)
    public ResponseEntity<PendingDeletionErrorResponse> handlePendingDeletion(PendingDeletionException exception,
            WebRequest request) {
        return ResponseEntity.status(exception.getStatus())
                .body(PendingDeletionErrorResponse.of(exception.getCode(), exception.getMessage(),
                        correlationId(request), exception.getScheduledDeletionAt(),
                        exception.getReactivationToken()));
    }

    /**
     * Code de suppression faux : le corps porte le nombre d'essais restants,
     * que l'ecran affiche sous les cases de saisie.
     */
    @ExceptionHandler(AccountDeletionService.InvalidDeletionCodeException.class)
    public ResponseEntity<InvalidDeletionCodeErrorResponse> handleInvalidDeletionCode(
            AccountDeletionService.InvalidDeletionCodeException exception, WebRequest request) {
        return ResponseEntity.status(exception.getStatus())
                .body(InvalidDeletionCodeErrorResponse.of(exception.getCode(), exception.getMessage(),
                        correlationId(request), exception.getAttemptsLeft()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException exception, WebRequest request) {
        List<FieldErrorResponse> details = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldErrorResponse(error.getField(), error.getDefaultMessage()))
                .toList();
        return ResponseEntity.badRequest()
                .body(ErrorResponse.of("VALIDATION_ERROR", "Requête invalide", details, correlationId(request)));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataConflict(DataIntegrityViolationException exception, WebRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of("DATA_CONFLICT", "Ces informations sont déjà utilisées", List.of(), correlationId(request)));
    }

    @ExceptionHandler(RedisConnectionFailureException.class)
    public ResponseEntity<ErrorResponse> handleOtpStoreUnavailable(RedisConnectionFailureException exception, WebRequest request) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ErrorResponse.of("OTP_SERVICE_UNAVAILABLE",
                        "Le service de vérification est indisponible. Réessayez dans quelques instants.",
                        List.of(), correlationId(request)));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponse> handleDataAccess(DataAccessException exception, WebRequest request) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ErrorResponse.of("DATABASE_UNAVAILABLE",
                        "Le service d'inscription est temporairement indisponible. Réessayez dans quelques instants.",
                        List.of(), correlationId(request)));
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

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception exception, WebRequest request) {
        log.error("Unhandled auth-service exception correlationId={} type={}", correlationId(request),
                exception.getClass().getSimpleName(), exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ErrorResponse.of("INTERNAL_ERROR", "Une erreur interne est survenue", List.of(), correlationId(request)));
    }

    private String correlationId(WebRequest request) {
        String header = request.getHeader("X-Correlation-Id");
        return header == null || header.isBlank() ? null : header;
    }
}
