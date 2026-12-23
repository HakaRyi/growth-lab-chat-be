package com.go.go.chat.websocket;

import java.util.UUID;

/**
 * Cross-instance Redis Pub/Sub signal instructing every Backend Instance holding sessions for
 * {@code accountId} to drop room subscriptions or revoke active sessions immediately ({@code GOP-63 AC-09}).
 */
public record ChatRedisRevocationMessage(
        String originInstanceId,
        UUID accountId,
        UUID roomId,
        UUID projectId,
        String reason) {
}
