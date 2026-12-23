package com.go.go.chat.websocket;

import java.util.UUID;

/** Cross-instance Redis Pub/Sub envelope for room/channel broadcast events ({@code GOP-63 AC-07}). */
public record ChatRedisRoomBroadcastMessage(
        String originInstanceId,
        UUID roomId,
        UUID projectId,
        ChatEventPayload event) {
}
