package com.tatkal.auth_service.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record LoginRequestDTO(
    @NotBlank (message = "email is required")
    @Email (message = "invalid email")
    String email,

    @NotBlank(message = "password is required")
    String password
) {
    
}
