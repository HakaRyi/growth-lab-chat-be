package com.go.go.exception;

import com.go.go.common.ErrorCode;

public class ResourceNotFoundException extends AppException {

    public ResourceNotFoundException(String message) {
        super(ErrorCode.RESOURCE_NOT_FOUND, message);
    }

    /**
     * Allows callers (e.g., Chat DM target lookup) to emit a specific 404 ErrorCode such as ACCOUNT_NOT_FOUND
     * while preserving backward compatibility for existing 1-arg callers.
     */
    public ResourceNotFoundException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
