package com.go.go.auth.dtos;

import java.time.Instant;
import java.util.UUID;

public record DeviceSessionResponse(UUID id, String deviceName, String authProvider, String ipAddress,
                                    Instant issuedAt, Instant lastUsedAt,
                                    Instant expiresAt, boolean current, String status) {}
