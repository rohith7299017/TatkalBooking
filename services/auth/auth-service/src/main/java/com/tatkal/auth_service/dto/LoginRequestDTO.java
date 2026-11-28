package com.tatkal.auth_service.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record LoginRequestDTO(
    @NotBlank (message = "email is required")
    @Email (message = "invalid email")
    String email,

    @Pattern (regexp = "^(?=.*[A-Za-z])(?=.*\\d).{8,}$", message = "password is required")
    String password
) {
    
}
