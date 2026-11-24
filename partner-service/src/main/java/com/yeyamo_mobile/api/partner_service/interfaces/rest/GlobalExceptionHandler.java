package com.yeyamo_mobile.api.partner_service.interfaces.rest;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import com.yeyamo_mobile.api.partner_service.application.PartnerException;

import jakarta.servlet.http.HttpServletRequest;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(PartnerException.class)
    ResponseEntity<ErrorResponse> business(PartnerException exception, HttpServletRequest request) {
        return ResponseEntity.status(exception.getStatus()).body(ErrorResponse.of(exception.getCode(),
                exception.getMessage(), exception.getDetails(), request.getHeader("X-Correlation-ID")));
    }

    /** Sans ce cas, un refus de @PreAuthorize retombait dans le fourre-tout et sortait en 500. */
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ErrorResponse> denied(AccessDeniedException exception, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ErrorResponse.of("FORBIDDEN",
                "Acces refuse", null, request.getHeader("X-Correlation-ID")));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorResponse> tooLarge(MaxUploadSizeExceededException exception, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(ErrorResponse.of("PARTNER_DOCUMENT_TOO_LARGE",
                "Photo trop lourde (8 Mo au maximum).", null, request.getHeader("X-Correlation-ID")));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> mismatch(MethodArgumentTypeMismatchException exception, HttpServletRequest request) {
        return ResponseEntity.badRequest().body(ErrorResponse.of("VALIDATION_ERROR", "Données invalides",
                List.of(new ErrorResponse.FieldError(exception.getName(), "valeur non reconnue")),
                request.getHeader("X-Correlation-ID")));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> validation(MethodArgumentNotValidException exception, HttpServletRequest request) {
        List<ErrorResponse.FieldError> details = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new ErrorResponse.FieldError(error.getField(), error.getDefaultMessage())).toList();
        return ResponseEntity.badRequest().body(ErrorResponse.of("VALIDATION_ERROR", "Données invalides", details,
                request.getHeader("X-Correlation-ID")));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> unexpected(Exception exception, HttpServletRequest request) {
        log.error("Unexpected partner-service error", exception);
        return ResponseEntity.status(500).body(ErrorResponse.of("INTERNAL_ERROR", "Une erreur interne est survenue",
                null, request.getHeader("X-Correlation-ID")));
    }
}
