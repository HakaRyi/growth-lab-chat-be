package com.go.go.chat.contract;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Scalar-only Spring application event published by {@code com.go.go.chat} and consumed by
 * {@code com.go.go.notification} without leaking MongoDB documents across module boundaries.
 */
public record ChatNotificationRequestedEvent(
        String eventType,
        UUID projectId,
        UUID actorAccountId,
        String targetType,
        UUID targetId,
        UUID roomId,
        String roomType,
        String roomName,
        String previewText,
        Set<UUID> recipientAccountIds,
        Instant occurredAt) {
}
