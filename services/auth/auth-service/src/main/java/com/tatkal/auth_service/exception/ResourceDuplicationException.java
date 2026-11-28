package com.tatkal.auth_service.exception;

import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;


@ResponseStatus(HttpStatus.CONFLICT)
public class ResourceDuplicationException extends RuntimeException{
    private static final String ERROR_CODE = "RESOURCE_ALREADY_EXISTS";

    public String getErrorCode() {
        return ERROR_CODE;
    }

    public ResourceDuplicationException(String message){
        super(message);
    }

    
}
