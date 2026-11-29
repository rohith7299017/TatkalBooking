package com.tatkal.auth_service.security;

import java.io.IOException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// Called when a request has no token, a bad token, or an expired token.
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final SecurityErrorWriter errorWriter;

    public RestAuthenticationEntryPoint(SecurityErrorWriter errorWriter) {
        this.errorWriter = errorWriter;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException ex) throws IOException {
        // Spring's JWT decoder reports expiry in the exception message.
        // We only inspect it to choose the error code; it is never echoed to the client.
        boolean expired = ex.getMessage() != null
                && ex.getMessage().toLowerCase().contains("expired");

        // RFC 6750: a 401 for bearer auth should say which scheme is expected.
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");

        errorWriter.write(request, response, HttpStatus.UNAUTHORIZED,
                expired ? "TOKEN_EXPIRED" : "TOKEN_INVALID",
                expired ? "Access token has expired" : "Missing or invalid access token");
    }
}