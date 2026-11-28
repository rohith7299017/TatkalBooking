package com.tatkal.auth_service.dto;

import com.tatkal.auth_service.entity.Role;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record RegisterResponseDTO(
    @NotBlank (message = "id is required")
    Long id, 
    @NotBlank(message = "name is required")
    String name,
    @NotBlank(message = "email is required")
    @Email (message = "invalid email")
    String email,
    @NotBlank(message = "role is required")
    Role role
) {
    
}
