package com.yeyamo_mobile.api.place_service.exception;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

import com.yeyamo_mobile.api.place_service.dto.ErrorResponse;
import com.yeyamo_mobile.api.place_service.dto.FieldErrorResponse;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApiException(ApiException exception, WebRequest request) {
        return ResponseEntity.status(exception.getStatus())
                // AP 2.2 : les champs mis en cause traversent, quand il y en a.
                .body(ErrorResponse.of(exception.getCode(), exception.getMessage(), exception.getDetails(),
                        correlationId(request)));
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
     * Une exception qui PORTE deja son code de statut le garde (AP 2.4).
     *
     * <p><strong>Le defaut corrige.</strong> {@code @ExceptionHandler(Exception.class)}
     * ci-dessous attrape tout, y compris {@code ResponseStatusException} -- la
     * classe de Spring dont le role est precisement de porter un statut. Un lieu
     * inconnu demande a {@code GET /internal/places/{id}/summary} levait donc un
     * 404 qui ressortait en {@code 500 INTERNAL_ERROR}. Le defaut touchait TOUTE
     * route de ce service qui leve cette exception, et il noyait les vraies pannes
     * dans le journal.</p>
     *
     * <p>Spring resout le gestionnaire le PLUS SPECIFIQUE : declarer
     * {@code ResponseStatusException} suffit a le sortir du filet general, sans
     * toucher a celui-ci.</p>
     *
     * <p>La raison portee par l'exception devient le code d'erreur quand elle en
     * est un -- {@code PLACE_NOT_FOUND} par exemple. A defaut, un code derive du
     * statut : jamais le message brut, qui pourrait nommer une ressource.</p>
     */
    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> handleResponseStatus(
            org.springframework.web.server.ResponseStatusException exception, WebRequest request) {
        HttpStatus status = HttpStatus.resolve(exception.getStatusCode().value());
        HttpStatus effective = status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status;
        String reason = exception.getReason();
        boolean codeLike = reason != null && reason.matches("[A-Z][A-Z0-9_]{2,}");
        return ResponseEntity.status(effective)
                .body(ErrorResponse.of(codeLike ? reason : effective.name(),
                        codeLike ? messageFor(effective) : "La requete n'a pas pu aboutir",
                        List.of(), correlationId(request)));
    }

    /** Un message court, qui ne nomme aucune ressource. */
    private static String messageFor(HttpStatus status) {
        return switch (status) {
            case NOT_FOUND -> "Ressource introuvable";
            case FORBIDDEN -> "Vous n'avez pas les droits requis pour cette operation";
            case CONFLICT -> "Cette operation entre en conflit avec l'etat actuel";
            case BAD_REQUEST -> "La requete est invalide";
            default -> "La requete n'a pas pu aboutir";
        };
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
