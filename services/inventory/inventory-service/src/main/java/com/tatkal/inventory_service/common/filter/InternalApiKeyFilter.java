package com.tatkal.inventory_service.common.filter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// Protects /internal/** (called only by booking-service). The gateway never routes these paths.
@Component
public class InternalApiKeyFilter extends OncePerRequestFilter {

    private final byte[] expectedHash;
    private final FilterErrorWriter errorWriter;

    public InternalApiKeyFilter(@Value("${app.internal-api-key}") String expectedKey, FilterErrorWriter errorWriter) {
        if (expectedKey == null || expectedKey.isBlank()) {
            // Fail startup: an empty key would let anything in.
            throw new IllegalStateException("INTERNAL_API_KEY must be set");
        }
        this.expectedHash = sha256(expectedKey);
        this.errorWriter = errorWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String provided = request.getHeader("X-Internal-Api-Key");
        // Hash both sides, then compare in constant time: no timing clue about how much of the key matched.
        boolean ok = provided != null && MessageDigest.isEqual(sha256(provided), expectedHash);
        if (!ok) {
            errorWriter.write(request, response, HttpStatus.UNAUTHORIZED,
                    "UNAUTHORIZED_INTERNAL", "Invalid or missing internal API key");
            return;   // never log the key or the header value
        }
        chain.doFilter(request, response);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}