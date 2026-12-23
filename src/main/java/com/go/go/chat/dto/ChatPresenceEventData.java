package com.go.go.chat.dto;

import com.go.go.chat.enums.ChatPresenceStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Credential-free real-time Presence event payload broadcast to authorized observers (AC-11).
 */
public record ChatPresenceEventData(
        UUID accountId,
        ChatPresenceStatus status,
        Instant lastSeenAt) {
}
