package com.tatkal.auth_service.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tatkal.auth_service.dto.UpdateProfileRequestDTO;
import com.tatkal.auth_service.dto.UserResponseDTO;
import com.tatkal.auth_service.exception.InvalidTokenException;
import com.tatkal.auth_service.service.UserService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    public UserResponseDTO me(@AuthenticationPrincipal Jwt jwt) {
        return userService.getProfile(userId(jwt));
    }

    @PutMapping("/me")
    public UserResponseDTO updateMe(@AuthenticationPrincipal Jwt jwt,
                                    @Valid @RequestBody UpdateProfileRequestDTO request) {
        return userService.updateProfile(userId(jwt), request);
    }

    // SECURITY: identity comes ONLY from the verified token's "sub" claim, never from a
    // path variable, query parameter or request body. Otherwise any user could read or
    // edit another user's profile by changing an ID (an IDOR vulnerability).
    private Long userId(Jwt jwt) {
        try {
            return Long.valueOf(jwt.getSubject());
        } catch (NumberFormatException | NullPointerException e) {
            throw new InvalidTokenException();
        }
    }
}