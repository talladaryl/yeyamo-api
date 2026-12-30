package com.yeyamo_mobile.api.admin_service.exception;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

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

    /**
     * Toute exception non prevue est JOURNALISEE avant d'etre rendue (G0.6).
     *
     * <p><strong>Le defaut.</strong> Ce gestionnaire attrapait, rendait 500, et
     * n'ecrivait rien. Cote serveur, une panne devenait un simple
     * {@code status=500} dans le journal d'acces, sans type, sans pile, sans
     * rien. C'est exactement ce qu'a montre la recette du 30/12 sur
     * {@code POST /places} : « aucune exception journalisee, seulement
     * status=500 ». Le meme defaut existait dans trois services.</p>
     *
     * <p><strong>Ce qui est ecrit.</strong> Le type de l'exception, le
     * correlationId, et la pile. Jamais le corps de la requete, jamais un
     * en-tete, jamais un parametre. Le message technique arrive avec la pile :
     * c'est voulu, c'est lui qui nomme la contrainte ou la colonne. Les
     * exceptions dont le message peut citer une VALEUR -- une violation
     * d'unicite en nomme une -- sont interceptees avant d'arriver ici et
     * rendues en 409 par le starter, precisement pour ne pas les recopier.</p>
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
