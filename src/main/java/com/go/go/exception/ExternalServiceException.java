package com.go.go.exception;

import com.go.go.common.ErrorCode;
import lombok.Getter;
import org.springframework.http.HttpStatus;

/** Exception thrown when an upstream external provider fails or is not configured. */
@Getter
public class ExternalServiceException extends AppException {

    private final HttpStatus status;

    public ExternalServiceException(HttpStatus status, ErrorCode errorCode, String message) {
        super(errorCode, message);
        this.status = status;
    }

    public ExternalServiceException(HttpStatus status, ErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
        this.status = status;
    }
}
