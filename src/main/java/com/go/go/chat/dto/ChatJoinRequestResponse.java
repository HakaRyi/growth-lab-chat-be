package com.go.go.chat.dto;

import java.time.Instant;
import java.util.UUID;

public record ChatJoinRequestResponse(
        UUID requestId,
        UUID roomId,
        UUID accountId,
        String displayName,
        String avatarUrl,
        UUID addedBy,
        Instant requestedAt) {
}
