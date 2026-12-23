package com.go.go.chat.websocket;

import com.go.go.chat.enums.ChatEventType;
import java.time.Instant;
import java.util.UUID;

public record ChatEventPayload(
        ChatEventType eventType,
        UUID roomId,
        UUID projectId,
        Instant timestamp,
        Object data) {
}
