package com.tatkal.auth_service.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tatkal.auth_service.dto.LoginRequestDTO;
import com.tatkal.auth_service.dto.LoginResponseDTO;
import com.tatkal.auth_service.dto.RegisterRequestDTO;
import com.tatkal.auth_service.dto.RegisterResponseDTO;
import com.tatkal.auth_service.service.AuthService;

import jakarta.validation.Valid;

@RestController 
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService){
        this.authService = authService;
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponseDTO> register(@Valid@RequestBody RegisterRequestDTO requestDTO){
        RegisterResponseDTO responseDTO = authService.register(requestDTO);
        return ResponseEntity.status(HttpStatus.CREATED).body(responseDTO);
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponseDTO> login(@Valid@RequestBody LoginRequestDTO requestDTO){
        LoginResponseDTO responseDTO = authService.login(requestDTO);
        return ResponseEntity.status(HttpStatus.OK).body(responseDTO);
    }

}
