package com.go.go.chat.service;

import java.util.Set;
import java.util.UUID;

/** Manages ephemeral WebSocket typing indicators backed by Redis TTL keys and automatic cleanup ({@code GOP-45}). */
public interface ChatTypingService {

    void handleTyping(UUID roomId, UUID callerAccountId, boolean typing);

    Set<UUID> getActiveTypingAccountIds(UUID roomId);

    void clearTypingForRoom(UUID roomId, UUID projectId, UUID accountId, boolean broadcastStop);

    void clearAllTypingForAccount(UUID accountId);
}
