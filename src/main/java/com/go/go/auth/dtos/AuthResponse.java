package com.go.go.auth.dtos;

import java.time.Instant;
import java.util.UUID;

public record AuthResponse(
    String accessToken,
    String refreshToken,
    String tokenType,
    Instant accessTokenExpiresAt,
    UUID accountId,
    String email,
    String name)
    implements LoginResult {}
