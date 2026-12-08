package com.tatkal.inventory_service.common.security;

import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// SECURITY: this service trusts X-User-Id / X-User-Roles because only the gateway can reach it
// (the gateway strips client-supplied copies). Never expose this port to the internet.
@Component
public class GatewayHeaderFilter extends OncePerRequestFilter {

    static final String ATTR = "tatkal.currentUser";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String idHeader = request.getHeader("X-User-Id");
        if (idHeader != null) {
            try {
                long userId = Long.parseLong(idHeader.trim());
                request.setAttribute(ATTR, new CurrentUser(userId, parseRoles(request.getHeader("X-User-Roles"))));
            } catch (NumberFormatException ignored) {
                // A malformed ID counts as "no user", so the guard answers 401 later.
            }
        }
        chain.doFilter(request, response);
    }

    // Assumes comma-separated roles ("PASSENGER,ADMIN"); confirm the format with the gateway developer.
    private Set<String> parseRoles(String header) {
        if (header == null || header.isBlank()) return Set.of();
        return Arrays.stream(header.split(","))
                .map(String::trim).map(String::toUpperCase)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }
}