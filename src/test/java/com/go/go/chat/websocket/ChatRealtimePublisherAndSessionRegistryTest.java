package com.go.go.chat.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.enums.ChatEventType;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

class ChatRealtimePublisherAndSessionRegistryTest {

    @Test
    void publishToRoomRoutesProjectAndGlobalTopicsAndMetersErrors() {
        SimpMessagingTemplate template = mock(SimpMessagingTemplate.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        ChatRealtimePublisherImpl publisher = ChatRealtimePublisherImpl.forTesting(template, new ChatMetrics(meterRegistry));

        UUID roomId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        ChatEventPayload event = new ChatEventPayload(
                ChatEventType.MESSAGE_CREATED, roomId, projectId, Instant.now(), Map.of("seq", 1));

        publisher.publishToRoom(roomId, projectId, event);
        verify(template).convertAndSend("/topic/projects." + projectId + ".rooms." + roomId, event);

        publisher.publishToRoom(roomId, null, event);
        verify(template).convertAndSend("/topic/rooms." + roomId, event);

        doThrow(new MessagingException("broker down")).when(template).convertAndSend(eq("/topic/rooms." + roomId), eq(event));
        publisher.publishToRoom(roomId, null, event);
        assertThat(meterRegistry.get("chat.ws.broadcast.errors").tag("eventType", "MESSAGE_CREATED").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void sessionRegistryPublishesAccessRevokedWithoutSensitiveFieldsAndClearsSessions() {
        ChatRealtimePublisher publisher = mock(ChatRealtimePublisher.class);
        ChatSessionRegistryImpl registry = ChatSessionRegistryImpl.forTesting(publisher);
        UUID accountId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();

        registry.registerSession(accountId, "s1");
        registry.registerSubscription("s1", roomId);

        registry.revokeRoomAccess(accountId, roomId, projectId, "REMOVED_FROM_GROUP");
        ArgumentCaptor<ChatEventPayload> payloadCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(publisher).publishToUser(eq(accountId), payloadCaptor.capture());

        ChatEventPayload emitted = payloadCaptor.getValue();
        assertThat(emitted.eventType()).isEqualTo(ChatEventType.ACCESS_REVOKED);
        assertThat(emitted.roomId()).isEqualTo(roomId);
        // GOP-38: verify WS payload does not carry credentials or email
        String serialized = String.valueOf(emitted.data()).toLowerCase();
        assertThat(serialized).doesNotContain("password", "token", "jwt", "secret", "email");

        registry.revokeAllSessions(accountId, "ACCOUNT_DISABLED");
        assertThat(registry.getActiveSessionIds(accountId)).isEmpty();
    }

    @Test
    void outboundAccessGuardDropsMessagesForRevokedRoomSubscriptionsOnly() {
        ChatRealtimePublisher publisher = mock(ChatRealtimePublisher.class);
        ChatSessionRegistryImpl registry = ChatSessionRegistryImpl.forTesting(publisher);
        ChatOutboundAccessGuardInterceptor guard = new ChatOutboundAccessGuardInterceptor(registry);
        UUID accountId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();

        registry.registerSession(accountId, "sess-guard-1");
        registry.registerSubscription("sess-guard-1", roomId);

        Message<?> allowedRoomMsg = buildOutboundRoomMessage(
                "sess-guard-1", "/topic/projects." + projectId + ".rooms." + roomId);
        assertThat(guard.preSend(allowedRoomMsg, mock(MessageChannel.class))).isNotNull();

        registry.revokeRoomAccess(accountId, roomId, projectId, "REMOVED_FROM_GROUP");

        Message<?> blockedRoomMsg = buildOutboundRoomMessage(
                "sess-guard-1", "/topic/projects." + projectId + ".rooms." + roomId);
        assertThat(guard.preSend(blockedRoomMsg, mock(MessageChannel.class))).isNull();

        Message<?> userNotificationMsg = buildOutboundRoomMessage(
                "sess-guard-1", "/user/" + accountId + "/queue/chat.notifications");
        assertThat(guard.preSend(userNotificationMsg, mock(MessageChannel.class))).isNotNull();
    }

    private static Message<?> buildOutboundRoomMessage(String sessionId, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.MESSAGE);
        accessor.setSessionId(sessionId);
        accessor.setDestination(destination);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
