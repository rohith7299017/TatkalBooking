package com.tatkal.booking.common.filter;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.tatkal.booking.common.error.ApiErrorResponse;
import com.tatkal.booking.common.error.ErrorCode;
import com.tatkal.booking.common.security.AuthenticatedUser;
import com.tatkal.booking.common.security.UserContext;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;

/**
 * Extracts trusted identity headers set by the API Gateway on /api/** routes.
 * JWT validation is intentionally NOT performed here — only the gateway validates JWTs
 * and strips spoofed client headers before forwarding.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class GatewayHeaderFilter extends OncePerRequestFilter {

    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String USER_ROLES_HEADER = "X-User-Roles";
    public static final String USER_EMAIL_HEADER = "X-User-Email";

    private final ObjectMapper objectMapper;

    public GatewayHeaderFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        // Only /api/** routes come through the gateway with identity headers.
        // /internal/payments/webhook is protected by HMAC signature, and /actuator/** is ops traffic.
        return !path.startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String userId = request.getHeader(USER_ID_HEADER);
        if (userId == null || userId.isBlank()) {
            writeForbidden(request, response, "Missing required gateway identity header");
            return;
        }

        Set<String> roles = parseRoles(request.getHeader(USER_ROLES_HEADER));
        String email = request.getHeader(USER_EMAIL_HEADER);
        AuthenticatedUser user = new AuthenticatedUser(
                userId.trim(),
                roles,
                email == null ? null : email.trim());

        if (isAdminPath(request.getRequestURI()) && !user.isAdmin()) {
            writeForbidden(request, response, "ADMIN role is required for this endpoint");
            return;
        }

        request.setAttribute(UserContext.REQUEST_ATTRIBUTE, user);
        filterChain.doFilter(request, response);
    }

    private Set<String> parseRoles(String rolesHeader) {
        if (rolesHeader == null || rolesHeader.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(rolesHeader.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(String::toUpperCase)
                .collect(Collectors.toUnmodifiableSet());
    }

    private boolean isAdminPath(String path) {
        return path.startsWith("/api/bookings/admin/")
                || path.equals("/api/bookings/admin")
                || path.startsWith("/api/payments/admin/")
                || path.equals("/api/payments/admin");
    }

    private void writeForbidden(
            HttpServletRequest request,
            HttpServletResponse response,
            String message) throws IOException {
        ApiErrorResponse body = ApiErrorResponse.of(
                ErrorCode.FORBIDDEN,
                message,
                request.getRequestURI(),
                MDC.get(CorrelationIdFilter.MDC_KEY),
                List.of());
        response.setStatus(ErrorCode.FORBIDDEN.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
