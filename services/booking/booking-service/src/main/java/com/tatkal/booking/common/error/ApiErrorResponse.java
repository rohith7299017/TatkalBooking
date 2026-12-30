package com.tatkal.booking.common.error;

import java.time.Instant;
import java.util.List;

/**
 * Standard error payload matching auth-service and api-gateway exactly:
 * timestamp, status, code, message, path, correlationId, details.
 */
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String code,
        String message,
        String path,
        String correlationId,
        List<String> details) {

    public static ApiErrorResponse of(
            ErrorCode errorCode,
            String message,
            String path,
            String correlationId,
            List<String> details) {
        return new ApiErrorResponse(
                Instant.now(),
                errorCode.status().value(),
                errorCode.name(),
                message,
                path,
                correlationId,
                details == null ? List.of() : List.copyOf(details));
    }
}
