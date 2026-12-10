package com.tatkal.auth_service.dto;

public record LoginResponseDTO(
    String accessToken,
    String refreshToken,
    String tokenType,
    long expiresIn
) {
} 
