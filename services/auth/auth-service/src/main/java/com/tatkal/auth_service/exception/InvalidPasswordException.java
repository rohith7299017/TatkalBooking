package com.tatkal.auth_service.exception;

import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;

@ResponseStatus(HttpStatus.UNAUTHORIZED)
public class InvalidPasswordException extends RuntimeException{
        private static final String ERROR_CODE = "INVALID_EMAIL_OR_PASSWORD";

    public String getErrorCode() {
        return ERROR_CODE;
    }

    public InvalidPasswordException(){
        super("invalid email or password");
    }
}