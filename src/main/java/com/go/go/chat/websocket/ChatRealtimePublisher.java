package com.go.go.chat.websocket;

import java.util.UUID;

public interface ChatRealtimePublisher {

    void publishToRoom(UUID roomId, UUID projectId, ChatEventPayload event);

    void publishToUser(UUID accountId, ChatEventPayload event);
}
