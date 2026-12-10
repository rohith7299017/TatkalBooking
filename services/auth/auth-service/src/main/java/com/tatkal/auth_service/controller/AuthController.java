package com.tatkal.auth_service.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tatkal.auth_service.dto.LoginRequestDTO;
import com.tatkal.auth_service.dto.LoginResponseDTO;
import com.tatkal.auth_service.dto.RefreshTokenRequestDTO;
import com.tatkal.auth_service.dto.RegisterRequestDTO;
import com.tatkal.auth_service.dto.RegisterResponseDTO;
import com.tatkal.auth_service.service.AuthService;
import com.tatkal.auth_service.service.RefreshTokenService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService, RefreshTokenService refreshTokenService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponseDTO> register(@Valid @RequestBody RegisterRequestDTO requestDTO) {
        RegisterResponseDTO responseDTO = authService.register(requestDTO);
        return ResponseEntity.status(HttpStatus.CREATED).body(responseDTO);
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponseDTO> login(@Valid @RequestBody LoginRequestDTO requestDTO) {
        return tokenResponse(authService.login(requestDTO));
    }

    @PostMapping("/refresh")
    public ResponseEntity<LoginResponseDTO> refresh(@Valid @RequestBody RefreshTokenRequestDTO requestDTO) {
        return tokenResponse(authService.refresh(requestDTO));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshTokenRequestDTO requestDTO) {
        authService.logout(requestDTO);
        return ResponseEntity.noContent().build(); // always 204, even for unknown tokens
    }

    // Responses containing tokens must never be cached by browsers or proxies.
    private ResponseEntity<LoginResponseDTO> tokenResponse(LoginResponseDTO body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

}