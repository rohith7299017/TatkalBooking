package com.tatkal.inventory_service.common.exception;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

public record ApiError(
        String timestamp,
        int status,
        String code,
        String message,
        String path,
        String correlationId,
        List<Object> details) {

    public record FieldDetail(String field, String message) {}

    public static ApiError of(int status, String code, String message,
                              String path, String correlationId, List<Object> details) {
        return new ApiError(Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                status, code, message, path, correlationId, details);
    }
}