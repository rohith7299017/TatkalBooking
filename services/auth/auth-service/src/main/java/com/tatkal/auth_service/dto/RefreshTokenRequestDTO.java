package com.tatkal.auth_service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RefreshTokenRequestDTO(
    // Size cap: refuse absurdly large input before we hash it.
    @NotBlank(message = "refreshToken is required")
    @Size(max = 512, message = "refreshToken is too long")
    String refreshToken
) {
}