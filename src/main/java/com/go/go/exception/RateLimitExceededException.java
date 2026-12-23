package com.go.go.exception;

import com.go.go.common.ErrorCode;
import lombok.Getter;

/**
 * Thrown when a caller exceeds a configured request rate limit; maps to HTTP {@code 429 TOO_MANY_REQUESTS}
 * with a {@code Retry-After} response header.
 */
@Getter
public class RateLimitExceededException extends AppException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(String message, long retryAfterSeconds) {
        super(ErrorCode.RATE_LIMIT_EXCEEDED, message);
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }
}
