package com.tatkal.inventory.common.filter;

import com.tatkal.inventory.common.config.AppProperties;
import com.tatkal.inventory.common.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Protects /internal/** endpoints with a shared API key sent by booking-service.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class InternalApiKeyFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "X-Internal-Api-Key";

    private final AppProperties properties;
    private final FilterErrorWriter errorWriter;

    public InternalApiKeyFilter(AppProperties properties, FilterErrorWriter errorWriter) {
        this.properties = properties;
        this.errorWriter = errorWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String configuredKey = properties.internalApiKey();
        String providedKey = request.getHeader(HEADER_NAME);

        // Fail closed when the server key is missing or blank.
        if (configuredKey == null || configuredKey.isBlank() || providedKey == null || providedKey.isBlank()) {
            errorWriter.write(request, response, ErrorCode.UNAUTHORIZED_INTERNAL, "Missing or invalid internal API key");
            return;
        }

        // Constant-time comparison avoids timing side-channels on the shared secret.
        boolean matches = MessageDigest.isEqual(
                configuredKey.getBytes(StandardCharsets.UTF_8),
                providedKey.getBytes(StandardCharsets.UTF_8));
        if (!matches) {
            errorWriter.write(request, response, ErrorCode.UNAUTHORIZED_INTERNAL, "Missing or invalid internal API key");
            return;
        }

        filterChain.doFilter(request, response);
    }
}
