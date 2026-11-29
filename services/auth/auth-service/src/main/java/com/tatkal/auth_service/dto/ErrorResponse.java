package com.tatkal.auth_service.dto;

import java.util.List;

// Section 10 error body. Every error from auth-service (and the gateway) uses this shape.
public record ErrorResponse(
        String timestamp,
        int status,
        String code,
        String message,
        String path,
        String correlationId,
        List<Object> details) {
}