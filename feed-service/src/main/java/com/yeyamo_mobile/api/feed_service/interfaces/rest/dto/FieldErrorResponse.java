package com.yeyamo_mobile.api.feed_service.interfaces.rest.dto;

/** One invalid field, as reported by {@code VALIDATION_ERROR}. */
public record FieldErrorResponse(String field, String message) {
}
