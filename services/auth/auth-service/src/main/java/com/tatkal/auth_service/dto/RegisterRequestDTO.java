package com.tatkal.auth_service.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequestDTO(
    @NotBlank(message = "name is required")
    @Size(min = 2, max = 100, message = "name must be between 2 and 100 charecters")
    String name,

    @NotBlank(message = "email is required")
    @Email(message = "invalid email format")
    String email,

    @Pattern(regexp="^(\\+91)?[6-9]\\d{9}", message = "phone number must be 10 digits with an optional +91")
    String phone,

    @Pattern (regexp = "^(?=.*[A-Za-z])(?=.*\\d).{8,}$", message = "password must be atleast 8 chars long with atleast one alphabet and digit")
    String password
) {

}


