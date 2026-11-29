package com.tatkal.auth_service.dto;

import java.util.List;

import org.springframework.data.domain.Page;

// Our own page shape instead of serializing Spring's Page directly, so the JSON
// contract doesn't change if Spring changes how Page is serialized.
public record PageResponseDTO<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public static <T> PageResponseDTO<T> from(Page<T> p) {
        return new PageResponseDTO<>(
                p.getContent(), p.getNumber(), p.getSize(),
                p.getTotalElements(), p.getTotalPages());
    }
}