package com.go.go.exception;

import com.go.go.common.ErrorCode;

/**
 * Caller is authenticated and is a project member, but the role rules forbid
 * this action; mapped to 403.
 */
public class MembershipForbiddenException extends AppException {
    public MembershipForbiddenException(String message) {
        super(ErrorCode.MEMBERSHIP_ROLE_FORBIDDEN, message);
    }

    /**
     * Allows callers (e.g., ChatAccessPolicy) to emit PROJECT_ACCESS_DENIED (403)
     * while preserving backward compatibility for existing 1-arg callers.
     */
    public MembershipForbiddenException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}