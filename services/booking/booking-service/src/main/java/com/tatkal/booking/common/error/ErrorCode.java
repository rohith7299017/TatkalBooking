package com.tatkal.booking.common.error;

import org.springframework.http.HttpStatus;

/**
 * Standard error codes defined in Section 15 of the Booking Service specification.
 * Note: A few 409/422 code names were truncated in the draft spec text pasted for M1;
 * those will be added once confirmed with the team so public contracts are never guessed.
 */
public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
    UNAUTHORIZED_WEBHOOK(HttpStatus.UNAUTHORIZED),
    ADMISSION_REQUIRED(HttpStatus.FORBIDDEN),
    ADMISSION_INVALID(HttpStatus.FORBIDDEN),
    FORBIDDEN(HttpStatus.FORBIDDEN),
    NOT_FOUND(HttpStatus.NOT_FOUND),
    WINDOW_CLOSED(HttpStatus.CONFLICT),
    INSUFFICIENT_SEATS(HttpStatus.CONFLICT),
    HOLD_EXPIRED(HttpStatus.CONFLICT),
    INVENTORY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

    private final HttpStatus status;

    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
