package com.go.go.chat.websocket;

import java.util.UUID;

public interface ChatSessionRegistry {

    void revokeRoomAccess(UUID accountId, UUID roomId, UUID projectId, String reason);

    void revokeAllSessions(UUID accountId, String reason);
}
