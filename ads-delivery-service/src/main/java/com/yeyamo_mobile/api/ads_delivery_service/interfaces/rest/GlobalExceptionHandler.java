package com.yeyamo_mobile.api.ads_delivery_service.interfaces.rest;

import java.util.List;
import java.util.NoSuchElementException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.yeyamo_mobile.api.ads_delivery_service.interfaces.rest.dto.ErrorResponse;
import com.yeyamo_mobile.api.ads_delivery_service.interfaces.rest.dto.FieldErrorResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

/**
 * Error contract of ads-delivery-service.
 *
 * <p>This service had no {@code @RestControllerAdvice} at all, so every
 * failure left through Spring's default body
 * ({@code {timestamp, status, error, path}}), which carries no
 * {@code code}: the mobile normaliser could only show a generic sentence
 * (RAPPORT_16 §C2.2). Every response produced here uses the exact payload of
 * {@code user-service}.</p>
 *
 * <p>ads-delivery-service declares no business exception class of its own. The handlers below
 * therefore cover the framework exceptions plus the two JDK exceptions this
 * code base uses as authorization and lookup failures.</p>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    /** A reason that already looks like a business code is kept as-is. */
    private static final java.util.regex.Pattern CODE_LIKE = java.util.regex.Pattern.compile("[A-Z][A-Z0-9_]*");

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> invalidBody(MethodArgumentNotValidException exception, HttpServletRequest request) {
        List<FieldErrorResponse> details = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldErrorResponse(error.getField(), error.getDefaultMessage())).toList();
        return body(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Données invalides", details, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ErrorResponse> invalidParameters(ConstraintViolationException exception, HttpServletRequest request) {
        List<FieldErrorResponse> details = exception.getConstraintViolations().stream()
                .map(violation -> new FieldErrorResponse(String.valueOf(violation.getPropertyPath()), violation.getMessage()))
                .toList();
        return body(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Données invalides", details, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> malformed(HttpMessageNotReadableException exception, HttpServletRequest request) {
        return body(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "Requête illisible", List.of(), request);
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorResponse> invalidParameter(Exception exception, HttpServletRequest request) {
        String field = exception instanceof MissingServletRequestParameterException missing
                ? missing.getParameterName()
                : ((MethodArgumentTypeMismatchException) exception).getName();
        return body(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "Paramètre invalide",
                List.of(new FieldErrorResponse(field, "Paramètre invalide")), request);
    }

    /**
     * Spring Security's own failure, and the bare {@code SecurityException} this
     * code base throws for the same purpose — which used to surface as a 500
     * instead of a 403 (RAPPORT_16 §C1.4, point 15).
     */
    @ExceptionHandler({AccessDeniedException.class, SecurityException.class})
    ResponseEntity<ErrorResponse> denied(Exception exception, HttpServletRequest request) {
        return body(HttpStatus.FORBIDDEN, "FORBIDDEN", "Accès refusé", List.of(), request);
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    ResponseEntity<ErrorResponse> notFound(Exception exception, HttpServletRequest request) {
        return body(HttpStatus.NOT_FOUND, "NOT_FOUND", "Ressource introuvable", List.of(), request);
    }

    /** {@code orElseThrow()} with no argument, which also used to end in a 500. */
    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<ErrorResponse> missingEntity(NoSuchElementException exception, HttpServletRequest request) {
        return body(HttpStatus.NOT_FOUND, "NOT_FOUND", "Ressource introuvable", List.of(), request);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorResponse> methodNotAllowed(HttpRequestMethodNotSupportedException exception,
            HttpServletRequest request) {
        return body(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "Méthode non autorisée", List.of(), request);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ErrorResponse> status(ResponseStatusException exception, HttpServletRequest request) {
        HttpStatusCode statusCode = exception.getStatusCode();
        String reason = exception.getReason();
        String code = reason != null && CODE_LIKE.matcher(reason).matches() ? reason : derivedCode(statusCode);
        String message = reason == null || reason.equals(code) ? defaultMessage(statusCode) : reason;
        return ResponseEntity.status(statusCode)
                .body(ErrorResponse.of(code, message, List.of(), correlationId(request)));
    }

    /**
     * Last resort. The body never carries the exception message or a stack
     * trace; both go to the server log, with the correlation id the caller sent.
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> unexpected(Exception exception, HttpServletRequest request) {
        log.error("Unexpected ads-delivery-service error correlationId={}", correlationId(request), exception);
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Une erreur interne est survenue",
                List.of(), request);
    }

    private ResponseEntity<ErrorResponse> body(HttpStatus status, String code, String message,
            List<FieldErrorResponse> details, HttpServletRequest request) {
        return ResponseEntity.status(status).body(ErrorResponse.of(code, message, details, correlationId(request)));
    }

    private String correlationId(HttpServletRequest request) {
        if (request == null) return null;
        String header = request.getHeader("X-Correlation-ID");
        return header != null ? header : request.getHeader("X-Correlation-Id");
    }

    private String derivedCode(HttpStatusCode statusCode) {
        HttpStatus resolved = HttpStatus.resolve(statusCode.value());
        return resolved == null ? "HTTP_" + statusCode.value() : resolved.name();
    }

    private String defaultMessage(HttpStatusCode statusCode) {
        return statusCode.is5xxServerError() ? "Une erreur interne est survenue" : "Requête refusée";
    }
}
