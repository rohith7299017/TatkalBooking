package com.tatkal.auth_service.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tatkal.auth_service.dto.PageResponseDTO;
import com.tatkal.auth_service.dto.UserResponseDTO;
import com.tatkal.auth_service.service.UserService;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final UserService userService;

    public AdminController(UserService userService) {
        this.userService = userService;
    }

    // Layer 2 of 2: SecurityConfig already requires ADMIN for /api/admin/**.
    // Keeping the check on the method too means a future routing change can't expose it.
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/users")
    public PageResponseDTO<UserResponseDTO> listUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return userService.listUsers(page, size);
    }
}