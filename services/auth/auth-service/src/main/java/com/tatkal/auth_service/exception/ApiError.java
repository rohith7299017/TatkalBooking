package com.tatkal.auth_service.exception;

import java.util.List;

public record ApiError(
        String timestamp,
        int status,
        String code,
        String message,
        String path,
        String correlationId,
        List<FieldDetail> details) {

    public record FieldDetail(String field, String message) {}
}