package com.go.go.chat.controller;

import com.go.go.chat.service.ChatPresenceService;
import com.go.go.chat.websocket.ChatSessionRegistryImpl;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Controller;

/** Handles STOMP Presence and distributed session heartbeats over active WebSocket sessions. */
@Controller
@RequiredArgsConstructor
public class ChatPresenceStompController {

    private final ChatPresenceService chatPresenceService;
    private final ObjectProvider<ChatSessionRegistryImpl> sessionRegistryProvider;

    @MessageMapping("/chat.presence.heartbeat")
    public void handlePresenceHeartbeat(StompHeaderAccessor headerAccessor, Principal principal) {
        if (principal == null || headerAccessor == null) {
            return;
        }
        String sessionId = headerAccessor.getSessionId();
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        UUID callerAccountId;
        try {
            callerAccountId = UUID.fromString(principal.getName());
        } catch (IllegalArgumentException ex) {
            return;
        }
        chatPresenceService.handleHeartbeat(callerAccountId, sessionId);
        ChatSessionRegistryImpl sessionRegistry = sessionRegistryProvider.getIfAvailable();
        if (sessionRegistry != null) {
            sessionRegistry.refreshSession(callerAccountId, sessionId);
        }
    }
}
