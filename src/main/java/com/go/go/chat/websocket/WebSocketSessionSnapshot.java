package com.go.go.chat.websocket;

import java.time.Instant;
import java.util.UUID;

/**
 * Redis-backed WebSocket STOMP session metadata tracking which Backend Instance holds an active
 * connection ({@code GOP-63 AC-01..AC-06}). Intentionally excludes tokens, credentials, and emails ({@code AC-14}).
 */
public record WebSocketSessionSnapshot(
        String sessionId,
        UUID accountId,
        String instanceId,
        Instant connectedAt,
        Instant lastSeenAt,
        Instant expiresAt) {
}
