package com.go.go.chat.dto;

/** Optional REST heartbeat payload carrying a client-generated device identifier. */
public record ChatPresenceHeartbeatRequest(
        String deviceId) {
}
