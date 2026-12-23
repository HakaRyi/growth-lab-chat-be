package com.go.go.auth.dtos;

import java.time.Instant;

public record LoginLockoutResponse(String message, Instant lockedUntil, long retryAfterSeconds) {}
