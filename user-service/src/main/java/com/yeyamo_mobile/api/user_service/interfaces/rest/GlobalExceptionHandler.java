package com.yeyamo_mobile.api.user_service.interfaces.rest;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.yeyamo_mobile.api.user_service.application.exception.UserProfileException;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.ErrorResponse;
import com.yeyamo_mobile.api.user_service.interfaces.rest.dto.FieldErrorResponse;

import jakarta.servlet.http.HttpServletRequest;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(UserProfileException.class)
    ResponseEntity<ErrorResponse> business(UserProfileException exception, HttpServletRequest request) {
        return ResponseEntity.status(exception.getStatus()).body(ErrorResponse.of(exception.getCode(),
                exception.getMessage(), List.of(), request.getHeader("X-Correlation-ID")));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> validation(MethodArgumentNotValidException exception, HttpServletRequest request) {
        List<FieldErrorResponse> details = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldErrorResponse(error.getField(), error.getDefaultMessage())).toList();
        return ResponseEntity.badRequest().body(ErrorResponse.of("VALIDATION_ERROR", "Données invalides", details,
                request.getHeader("X-Correlation-ID")));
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
    ResponseEntity<ErrorResponse> accessDenied(
            org.springframework.security.access.AccessDeniedException exception,
            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ErrorResponse.of("ACCESS_DENIED",
                "Vous n'avez pas les droits requis pour cette operation", List.of(),
                request.getHeader("X-Correlation-ID")));
    }

    /**
     * Deux modifications du meme profil au meme instant (T2-A 7.2).
     *
     * <p>Ce n'est PAS une panne, et ce n'etait pourtant rendu qu'en 500, par le
     * fourre-tout ci-dessous : « Unexpected user-service error ». C'est un
     * conflit, donc 409, avec un code que l'application peut traduire -- elle
     * relit le profil et propose de recommencer.</p>
     *
     * <p>Le cas qui le declenchait le plus souvent a disparu : noter l'activite
     * n'ecrit plus l'entite entiere et ne lit plus le verrou. Ce qui reste ici,
     * c'est le conflit LEGITIME -- deux vraies modifications du profil -- et il
     * merite sa propre reponse.</p>
     */
    @ExceptionHandler(org.springframework.dao.OptimisticLockingFailureException.class)
    ResponseEntity<ErrorResponse> conflict(
            org.springframework.dao.OptimisticLockingFailureException exception,
            HttpServletRequest request) {
        log.warn("event=PROFILE_WRITE_CONFLICT errorType={}", exception.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse.of("PROFILE_MODIFIED_ELSEWHERE",
                "Votre profil a été modifié ailleurs. Rechargez la page, puis réessayez.", List.of(),
                request.getHeader("X-Correlation-ID")));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> unexpected(Exception exception, HttpServletRequest request) {
        log.error("Unexpected user-service error", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ErrorResponse.of("INTERNAL_ERROR",
                "Une erreur interne est survenue", List.of(), request.getHeader("X-Correlation-ID")));
    }
}
