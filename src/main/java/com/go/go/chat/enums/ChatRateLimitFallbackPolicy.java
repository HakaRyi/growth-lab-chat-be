package com.go.go.chat.enums;

/**
 * Defines how distributed rate limiting behaves when Redis is unavailable or times out.
 */
public enum ChatRateLimitFallbackPolicy {
    /**
     * Falls back to a bounded per-instance in-memory counter so API protection stays active
     * even when Redis is unreachable.
     */
    LOCAL_FALLBACK,
    /**
     * Rejects requests immediately with HTTP 429 when Redis is unavailable so global limits
     * cannot be bypassed across instances.
     */
    FAIL_CLOSED
}
