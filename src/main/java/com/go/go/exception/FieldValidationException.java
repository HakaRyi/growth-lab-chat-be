package com.go.go.exception;

import com.go.go.common.ErrorCode;
import java.util.Map;
import lombok.Getter;

/** Validation failure detected in the service layer; mapped to 400 with per-field details. */
@Getter
public class FieldValidationException extends AppException {

    private final Map<String, String> details;

    public FieldValidationException(String field, String message) {
        super(ErrorCode.VALIDATION_FAILED, "Validation failed");
        this.details = Map.of(field, message);
    }
}
