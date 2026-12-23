package com.go.go.chat.websocket;

import java.util.UUID;

/**
 * Phase 0 no-op fallback bean for {@link ChatRealtimePublisher} so REST services in Phase 1
 * can inject it and run tests before the full WebSocket broker implementation is merged.
 */
public class StubChatRealtimePublisher implements ChatRealtimePublisher {

    @Override
    public void publishToRoom(UUID roomId, UUID projectId, ChatEventPayload event) {
        // No-op until Phase 1 WebSocket implementation is merged.
    }

    @Override
    public void publishToUser(UUID accountId, ChatEventPayload event) {
        // No-op until Phase 1 WebSocket implementation is merged.
    }
}
