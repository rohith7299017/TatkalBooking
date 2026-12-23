package com.tatkal.inventory.common.exception;

import java.util.List;

/**
 * Standard error body shared with auth-service.
 */
public record ApiError(
        String timestamp,
        int status,
        String code,
        String message,
        String path,
        String correlationId,
        List<FieldDetail> details) {

    public record FieldDetail(String field, String message) {
    }
}
