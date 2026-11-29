package com.tatkal.auth_service.dto;

import java.time.Instant;

import com.tatkal.auth_service.entity.Role;
import com.tatkal.auth_service.entity.User;

// Response only: no passwordHash, no enabled flag. Never return the entity itself.
public record UserResponseDTO(
        Long id,
        String name,
        String email,
        String phone,
        Role role,
        Instant createdAt) {

    public static UserResponseDTO from(User user) {
        return new UserResponseDTO(
                user.getId(), user.getName(), user.getEmail(),
                user.getPhone(), user.getRole(), user.getCreatedAt());
    }
}