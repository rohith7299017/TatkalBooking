package com.tatkal.auth_service.exception;

public class InvalidTokenException extends RuntimeException {
    public InvalidTokenException() {
        super("Missing or invalid access token");
    }
}