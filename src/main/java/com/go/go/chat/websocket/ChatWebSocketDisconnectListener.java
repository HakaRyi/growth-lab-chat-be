package com.go.go.chat.websocket;

import com.go.go.chat.service.ChatPresenceService;
import com.go.go.chat.service.ChatTypingService;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/**
 * Tracks WebSocket STOMP session connect and disconnect events for account Presence ({@code GOP-46})
 * and clears orphaned typing indicators when the user's last active session disconnects ({@code GOP-45 AC-08}).
 */
@Component
@RequiredArgsConstructor
public class ChatWebSocketDisconnectListener {

    private final ObjectProvider<ChatPresenceService> chatPresenceServiceProvider;
    private final ObjectProvider<ChatTypingService> chatTypingServiceProvider;
    private final ObjectProvider<ChatSessionRegistryImpl> sessionRegistryProvider;

    @EventListener
    public void onSessionConnected(SessionConnectedEvent connectedEvent) {
        updateSessionLifecycle(connectedEvent.getMessage(), true);
    }

    @EventListener
    public void onSessionDisconnect(SessionDisconnectEvent disconnectEvent) {
        updateSessionLifecycle(disconnectEvent.getMessage(), false);
    }

    private void updateSessionLifecycle(Message<byte[]> stompMessage, boolean connected) {
        StompHeaderAccessor headerAccessor = StompHeaderAccessor.wrap(stompMessage);
        String sessionId = headerAccessor.getSessionId();
        Principal userPrincipal = headerAccessor.getUser();
        if (sessionId == null || userPrincipal == null) {
            return;
        }
        UUID accountId;
        try {
            accountId = UUID.fromString(userPrincipal.getName());
        } catch (IllegalArgumentException ignored) {
            return;
        }

        ChatPresenceService chatPresenceService = chatPresenceServiceProvider.getIfAvailable();
        if (chatPresenceService != null) {
            if (connected) {
                chatPresenceService.handleSessionConnected(accountId, sessionId);
            } else {
                chatPresenceService.handleSessionDisconnected(accountId, sessionId);
            }
        }

        if (!connected) {
            ChatSessionRegistryImpl sessionRegistry = sessionRegistryProvider.getIfAvailable();
            if (sessionRegistry != null) {
                sessionRegistry.unregisterSession(accountId, sessionId);
            }
            boolean hasOtherActiveSessions = sessionRegistry != null
                    && !sessionRegistry.getDistributedSessions(accountId).isEmpty();
            if (!hasOtherActiveSessions) {
                ChatTypingService typingService = chatTypingServiceProvider.getIfAvailable();
                if (typingService != null) {
                    typingService.clearAllTypingForAccount(accountId);
                }
            }
        }
    }
}
