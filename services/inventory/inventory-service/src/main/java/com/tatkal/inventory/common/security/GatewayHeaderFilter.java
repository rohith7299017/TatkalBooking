package com.tatkal.inventory.common.security;

import com.tatkal.inventory.common.exception.ErrorCode;
import com.tatkal.inventory.common.filter.FilterErrorWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reads gateway-injected identity headers (X-User-Id, X-User-Roles) and enforces
 * route-level access rules for /api/**. This service never validates JWTs itself.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class GatewayHeaderFilter extends OncePerRequestFilter {

    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String USER_ROLES_HEADER = "X-User-Roles";

    private final FilterErrorWriter errorWriter;

    public GatewayHeaderFilter(FilterErrorWriter errorWriter) {
        this.errorWriter = errorWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String userId = request.getHeader(USER_ID_HEADER);
        String rolesHeader = request.getHeader(USER_ROLES_HEADER);

        CurrentUser user = null;
        if (userId != null && !userId.isBlank()) {
            Set<String> roles = rolesHeader == null || rolesHeader.isBlank()
                    ? Set.of()
                    : Arrays.stream(rolesHeader.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(String::toUpperCase)
                    .collect(Collectors.toUnmodifiableSet());
            user = new CurrentUser(userId.trim(), roles);
            request.setAttribute(CurrentUser.REQUEST_ATTRIBUTE, user);
        }

        String path = request.getRequestURI();
        boolean isAdminRoute = path.startsWith("/api/catalog/admin/")
                || path.equals("/api/catalog/admin")
                || path.startsWith("/api/queue/admin/")
                || path.equals("/api/queue/admin");
        boolean isQueueRoute = path.startsWith("/api/queue/") || path.equals("/api/queue");

        if (isAdminRoute) {
            if (user == null || !user.hasRole("ADMIN")) {
                errorWriter.write(request, response, ErrorCode.FORBIDDEN, "Admin role is required");
                return;
            }
        } else if (isQueueRoute) {
            if (user == null) {
                errorWriter.write(request, response, ErrorCode.FORBIDDEN, "Authentication required");
                return;
            }
        }

        filterChain.doFilter(request, response);
    }
}
