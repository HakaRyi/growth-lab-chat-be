package com.go.go.chat.websocket;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

/**
 * Guards outbound STOMP room messages so revoked or unsubscribed local WebSocket sessions immediately
 * stop receiving room events after {@code ACCESS_REVOKED} on any instance ({@code GOP-63 AC-08, AC-09}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatOutboundAccessGuardInterceptor implements ChannelInterceptor {

    private static final Pattern ROOM_TOPIC_PATTERN =
            Pattern.compile("^/topic/(?:projects\\.[^.]+\\.)?rooms\\.([^.]+)$");

    private final ChatSessionRegistryImpl sessionRegistry;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getMessageType() != SimpMessageType.MESSAGE) {
            return message;
        }
        String destination = accessor.getDestination();
        String sessionId = accessor.getSessionId();
        if (destination == null || sessionId == null) {
            return message;
        }
        Matcher matcher = ROOM_TOPIC_PATTERN.matcher(destination);
        if (!matcher.matches()) {
            return message;
        }
        UUID roomId;
        try {
            roomId = UUID.fromString(matcher.group(1));
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (!sessionRegistry.isRoomSubscriptionActive(sessionId, roomId)) {
            log.debug("Dropped outbound WS room message for revoked/inactive session={} room={}", sessionId, roomId);
            return null;
        }
        return message;
    }
}
