package com.go.go.common.messaging;

/** Raised when an event payload contains forbidden sensitive fields or token values. */
public class SensitivePayloadException extends RuntimeException {

    public SensitivePayloadException(String message) {
        super(message);
    }
}
