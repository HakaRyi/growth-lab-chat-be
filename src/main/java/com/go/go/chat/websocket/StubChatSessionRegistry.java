package com.go.go.chat.websocket;

import java.util.UUID;

/**
 * Phase 0 no-op fallback bean for {@link ChatSessionRegistry} so Phase 1 services/listeners
 * can inject it and run tests before the full WebSocket session registry is merged.
 */
public class StubChatSessionRegistry implements ChatSessionRegistry {

    @Override
    public void revokeRoomAccess(UUID accountId, UUID roomId, UUID projectId, String reason) {
        // No-op until Phase 1 WebSocket implementation is merged.
    }

    @Override
    public void revokeAllSessions(UUID accountId, String reason) {
        // No-op until Phase 1 WebSocket implementation is merged.
    }
}
