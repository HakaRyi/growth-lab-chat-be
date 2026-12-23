package com.go.go.common;

import java.time.Instant;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ErrorResponse {

    private boolean success;
    private ErrorCode errorCode;
    private String message;
    private Map<String, String> details;
    private Instant timestamp;

    public static ErrorResponse of(ErrorCode errorCode, String message) {
        return new ErrorResponse(false, errorCode, message, null, Instant.now());
    }

    public static ErrorResponse of(ErrorCode errorCode, String message, Map<String, String> details) {
        return new ErrorResponse(false, errorCode, message, details, Instant.now());
    }
}
