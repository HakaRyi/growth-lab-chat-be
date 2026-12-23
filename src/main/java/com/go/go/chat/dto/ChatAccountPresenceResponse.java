package com.go.go.chat.dto;

import com.go.go.chat.enums.ChatPresenceStatus;
import java.time.Instant;
import java.util.UUID;

/** Visible Presence summary for an account authorized under Project or Group policy. */
public record ChatAccountPresenceResponse(
        UUID accountId,
        ChatPresenceStatus status,
        Instant lastSeenAt) {
}
