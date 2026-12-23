package com.go.go.exception;

import com.go.go.common.ErrorCode;

/** Business rule violation caused by the current resource state; mapped to 409 with its own error code. */
public class BusinessConflictException extends AppException {

    public BusinessConflictException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
