package com.go.go.chat.websocket;

import com.go.go.auth.contract.AccessTokenAuthenticator;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Authenticates STOMP CONNECT frames via {@link AccessTokenAuthenticator} and authorizes
 * room SUBSCRIBE destinations against active MongoDB chat memberships (F07 / CON-CHAT-01).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatStompAuthInterceptor implements ChannelInterceptor {

    private static final Pattern ROOM_TOPIC_PATTERN =
            Pattern.compile("^/topic/(?:projects\\.[^.]+\\.)?rooms\\.([^.]+)$");

    private final AccessTokenAuthenticator accessTokenAuthenticator;
    private final ChatRoomMemberRepository memberRepository;
    private final ChatSessionRegistryImpl sessionRegistry;
    private final ChatMetrics chatMetrics;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        switch (accessor.getCommand()) {
            case CONNECT -> handleConnect(accessor);
            case SUBSCRIBE -> handleSubscribe(accessor);
            case DISCONNECT -> handleDisconnect(accessor);
            default -> {
                // SEND / UNSUBSCRIBE / HEARTBEAT require no extra interception here
            }
        }
        return message;
    }

    private void handleConnect(StompHeaderAccessor accessor) {
        String authHeader = accessor.getFirstNativeHeader("Authorization");
        UUID accountId = accessTokenAuthenticator
                .authenticateAccessToken(authHeader)
                .orElseThrow(() -> new AccessDeniedException("Missing or invalid Bearer token in STOMP CONNECT"));

        Principal principal = new UsernamePasswordAuthenticationToken(
                accountId.toString(), null, List.of());
        accessor.setUser(principal);

        String sessionId = accessor.getSessionId();
        if (sessionId != null) {
            sessionRegistry.registerSession(accountId, sessionId);
        }
        if ("true".equalsIgnoreCase(accessor.getFirstNativeHeader("x-reconnect"))) {
            chatMetrics.incrementWsReconnect();
        }
    }

    private void handleSubscribe(StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        if (destination == null) {
            return;
        }
        Matcher matcher = ROOM_TOPIC_PATTERN.matcher(destination);
        if (!matcher.matches()) {
            return;
        }

        Principal user = accessor.getUser();
        if (user == null) {
            throw new AccessDeniedException("Unauthenticated WebSocket subscription");
        }

        UUID accountId = UUID.fromString(user.getName());
        UUID roomId;
        try {
            roomId = UUID.fromString(matcher.group(1));
        } catch (IllegalArgumentException ex) {
            throw new AccessDeniedException("Invalid chat room identifier in destination");
        }

        boolean isActiveMember = memberRepository
                .findByRoomIdAndAccountId(roomId, accountId)
                .map(member -> member.getStatus() == ChatMemberStatus.ACTIVE)
                .orElse(false);

        if (!isActiveMember) {
            log.warn("Blocked unauthorized WS subscribe: account={} room={}", accountId, roomId);
            throw new AccessDeniedException("You are not an active member of this chat room");
        }

        if (accessor.getSessionId() != null) {
            sessionRegistry.registerSubscription(accessor.getSessionId(), roomId);
        }
    }

    private void handleDisconnect(StompHeaderAccessor accessor) {
        String sessionId = accessor.getSessionId();
        if (sessionId == null) {
            return;
        }
        UUID accountId = accessor.getUser() != null ? UUID.fromString(accessor.getUser().getName()) : null;
        sessionRegistry.unregisterSession(accountId, sessionId);
    }
}
