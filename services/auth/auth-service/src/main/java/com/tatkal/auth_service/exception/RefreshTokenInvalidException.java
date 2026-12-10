package com.tatkal.auth_service.exception;

// One exception for unknown, expired, revoked and disabled-user cases,
// so a caller cannot tell which one happened.
public class RefreshTokenInvalidException extends RuntimeException {
    private static final String ERROR_CODE = "REFRESH_TOKEN_INVALID";

    public RefreshTokenInvalidException() {
        super("Invalid refresh token");
    }

    public String getErrorCode() {
        return ERROR_CODE;
    }
}