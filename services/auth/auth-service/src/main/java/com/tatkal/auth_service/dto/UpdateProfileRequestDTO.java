package com.tatkal.auth_service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// Deliberately has NO email or role field. Anything the client sends for them is
// ignored, which is how "email and role cannot be changed here" is enforced.
public record UpdateProfileRequestDTO(
        @NotBlank(message = "name is required")
        @Size(min = 2, max = 100, message = "name must be 2 to 100 characters")
        String name,

        // Same rule as registration. Copy your exact regex from RegisterRequestDTO.
        // Null is allowed (phone is optional) and clears the stored phone number.
        @Pattern(regexp = "^(\\+91)?\\d{10}$", message = "phone must be 10 digits, optional +91 prefix")
        String phone) {
}