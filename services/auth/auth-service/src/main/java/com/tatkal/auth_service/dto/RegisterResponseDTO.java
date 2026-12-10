package com.tatkal.auth_service.dto;

import com.tatkal.auth_service.entity.Role;

public record RegisterResponseDTO(
    Long id, 
    String name,
    String email,
    Role role
) {
    
}
