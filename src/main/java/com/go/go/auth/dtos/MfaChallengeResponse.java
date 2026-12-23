package com.go.go.auth.dtos;

import java.time.Instant;

public record MfaChallengeResponse(boolean mfaRequired, String challengeToken, Instant expiresAt)
    implements LoginResult {}
