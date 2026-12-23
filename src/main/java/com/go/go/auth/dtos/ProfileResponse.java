package com.go.go.auth.dtos;

import com.go.go.auth.entities.Provider;
import java.util.UUID;

public record ProfileResponse(
    UUID accountId,
    String email,
    String displayName,
    String avatarUrl,
    boolean enabled,
    boolean emailVerified,
    Provider provider,
    boolean mfaEnabled) {}
