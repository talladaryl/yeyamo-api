package com.yeyamo_mobile.api.graph_service.interfaces.dto;

/** One invalid field, as reported by {@code VALIDATION_ERROR}. */
public record FieldErrorResponse(String field, String message) {
}
