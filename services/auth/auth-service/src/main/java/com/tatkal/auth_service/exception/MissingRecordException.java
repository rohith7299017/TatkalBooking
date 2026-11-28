package com.tatkal.auth_service.exception;

import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class MissingRecordException extends RuntimeException{
    private static final String ERROR_CODE = "RECORD_MISSING_FROM_DB";

    public String getErrorCode() {
        return ERROR_CODE;
    }
    public MissingRecordException(String message){
        super(message);
    }
}