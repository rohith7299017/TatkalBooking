package com.tatkal.auth_service.exception;

import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;

@ResponseStatus(HttpStatus.UNAUTHORIZED)
public class InvalidCredentialsException extends RuntimeException {
    private static final String ERROR_CODE = "AUTH_INVALID_CREDENTIALS";

    public String getErrorCode() {
        return ERROR_CODE;
    }

    public InvalidCredentialsException() {
        super("invalid email or password");
    }
}