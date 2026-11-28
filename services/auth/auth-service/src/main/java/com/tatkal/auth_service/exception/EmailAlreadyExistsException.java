package com.tatkal.auth_service.exception;

import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;


@ResponseStatus(HttpStatus.CONFLICT)
public class EmailAlreadyExistsException extends RuntimeException{
    private static final String ERROR_CODE = "AUTH_EMAIL_EXISTS";

    public String getErrorCode() {
        return ERROR_CODE;
    }

    public EmailAlreadyExistsException(String message){
        super(message);
    }

    
}
