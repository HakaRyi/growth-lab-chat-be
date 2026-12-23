package com.go.go.chat.websocket;

import java.util.UUID;

/** Cross-instance Redis Pub/Sub envelope for user-targeted STOMP queue events ({@code GOP-63 AC-07}). */
public record ChatRedisUserBroadcastMessage(
        String originInstanceId,
        UUID accountId,
        ChatEventPayload event) {
}
