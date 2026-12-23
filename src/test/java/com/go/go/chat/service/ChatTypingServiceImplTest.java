package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatRedisProperties;
import com.go.go.chat.contract.ChatMessageSentEvent;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.chat.websocket.ChatSessionRegistryImpl;
import com.go.go.chat.websocket.ChatWebSocketDisconnectListener;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

class ChatTypingServiceImplTest {

    private ChatAccessPolicy chatAccessPolicy;
    private AccountQueryService accountQueryService;
    private ChatRoomRepository roomRepository;
    private ChatRealtimePublisher realtimePublisher;
    private ChatRedisService redisService;
    private ChatRedisProperties redisProperties;
    private ChatRedisKeyBuilder keyBuilder;
    private ChatTypingServiceImpl typingService;

    private final UUID projectId = UUID.randomUUID();
    private final UUID roomId = UUID.randomUUID();
    private final UUID accountId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        chatAccessPolicy = mock(ChatAccessPolicy.class);
        accountQueryService = mock(AccountQueryService.class);
        roomRepository = mock(ChatRoomRepository.class);
        realtimePublisher = mock(ChatRealtimePublisher.class);
        redisService = mock(ChatRedisService.class);
        redisProperties = new ChatRedisProperties();
        redisProperties.getTyping().setEnabled(true);
        redisProperties.getTyping().setTtlSeconds(5L);
        keyBuilder = new ChatRedisKeyBuilder(redisProperties);

        typingService = new ChatTypingServiceImpl(
                chatAccessPolicy,
                accountQueryService,
                providerOf(roomRepository),
                providerOf(realtimePublisher),
                providerOf(redisService),
                providerOf(keyBuilder),
                providerOf(redisProperties));

        lenient()
                .when(accountQueryService.findAccountSummariesByIds(Set.of(accountId)))
                .thenReturn(Map.of(accountId, new AccountSummary(accountId, "Luan", "luan@go.test", null, true)));

        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setProjectId(projectId);
        room.setRoomType(ChatRoomType.GROUP);
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setRoomId(roomId);
        member.setAccountId(accountId);
        member.setStatus(ChatMemberStatus.ACTIVE);
        lenient()
                .when(chatAccessPolicy.requireCanSendMessage(roomId, accountId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
    }

    @Test
    void startAndSendMessage_storesRedisTtlAndClearsTypingImmediatelyWithoutLeakingSecrets() {
        String stateKey = keyBuilder.typingStateKey(roomId, accountId);
        String roomKey = keyBuilder.typingRoomKey(roomId);
        String accountKey = keyBuilder.typingAccountRoomsKey(accountId);

        typingService.handleTyping(roomId, accountId, true);

        verify(redisService).set(eq(stateKey), eq("Luan"), eq(Duration.ofSeconds(5)));
        verify(redisService).zAddWithTtl(eq(roomKey), eq(accountId.toString()), anyDouble(), eq(Duration.ofSeconds(7)));
        verify(redisService).zAddWithTtl(eq(accountKey), eq(roomId.toString()), anyDouble(), eq(Duration.ofSeconds(10)));

        when(redisService.zRangeActiveAndPrune(eq(roomKey), anyDouble())).thenReturn(Set.of(accountId.toString()));
        when(redisService.exists(stateKey)).thenReturn(true);
        assertThat(typingService.getActiveTypingAccountIds(roomId)).containsExactly(accountId);

        // AC-07: Sending a message clears typing state and broadcasts TYPING_STOPPED
        typingService.onMessageSent(new ChatMessageSentEvent(roomId, projectId, accountId));
        verify(redisService).delete(stateKey);
        verify(redisService).zRemove(roomKey, accountId.toString());
        verify(redisService).zRemove(accountKey, roomId.toString());

        ArgumentCaptor<ChatEventPayload> captor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher, org.mockito.Mockito.times(2)).publishToRoom(eq(roomId), eq(projectId), captor.capture());
        assertThat(captor.getAllValues().get(0).eventType()).isEqualTo(ChatEventType.TYPING_STARTED);
        assertThat(captor.getAllValues().get(1).eventType()).isEqualTo(ChatEventType.TYPING_STOPPED);
        String serialized = String.valueOf(captor.getAllValues().get(0).data()).toLowerCase();
        assertThat(serialized).doesNotContain("password", "token", "jwt", "secret");

        // Second message send when user is no longer typing must not emit duplicate TYPING_STOPPED
        typingService.onMessageSent(new ChatMessageSentEvent(roomId, projectId, accountId));
        verify(realtimePublisher, org.mockito.Mockito.times(2)).publishToRoom(eq(roomId), eq(projectId), any());
    }

    @Test
    void disconnectLastSessionAndAccessRevocationClearTypingStatesImmediately() {
        String stateKey = keyBuilder.typingStateKey(roomId, accountId);
        ChatSessionRegistryImpl sessionRegistry = new ChatSessionRegistryImpl(
                providerOf(realtimePublisher),
                providerOf(redisService),
                providerOf(keyBuilder),
                providerOf(redisProperties),
                providerOf(null),
                providerOf(typingService));

        ChatWebSocketDisconnectListener disconnectListener = new ChatWebSocketDisconnectListener(
                providerOf(null), providerOf(typingService), providerOf(sessionRegistry));

        // Simulate user typing in room while connected on 1 session, then disconnecting last session (AC-08)
        sessionRegistry.registerSession(accountId, "sess-typing-1");
        typingService.handleTyping(roomId, accountId, true);

        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.DISCONNECT);
        accessor.setSessionId("sess-typing-1");
        accessor.setUser(new UsernamePasswordAuthenticationToken(accountId.toString(), null));
        Message<byte[]> disconnectMsg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        disconnectListener.onSessionDisconnect(new SessionDisconnectEvent(this, disconnectMsg, "sess-typing-1", CloseStatus.NORMAL));

        verify(redisService).delete(stateKey);
        ArgumentCaptor<ChatEventPayload> events = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher, org.mockito.Mockito.times(2)).publishToRoom(eq(roomId), eq(projectId), events.capture());
        assertThat(events.getAllValues().get(1).eventType()).isEqualTo(ChatEventType.TYPING_STOPPED);

        // Simulate user typing again, then admin revokes room access (AC-08)
        typingService.handleTyping(roomId, accountId, true);
        sessionRegistry.revokeRoomAccess(accountId, roomId, projectId, "REMOVED_FROM_GROUP");
        verify(redisService, org.mockito.Mockito.times(2)).delete(stateKey);
        verify(realtimePublisher, org.mockito.Mockito.times(4)).publishToRoom(eq(roomId), eq(projectId), any());
    }

    @Test
    void sweepExpiredTypingStatesEmitsStopWhenRedisKeyExpires() {
        String stateKey = keyBuilder.typingStateKey(roomId, accountId);
        typingService.handleTyping(roomId, accountId, true);
        when(redisService.isAvailable()).thenReturn(true);
        when(redisService.exists(stateKey)).thenReturn(false);

        typingService.sweepExpiredTypingStates();

        ArgumentCaptor<ChatEventPayload> captor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher, org.mockito.Mockito.times(2)).publishToRoom(eq(roomId), eq(projectId), captor.capture());
        assertThat(captor.getAllValues().get(1).eventType()).isEqualTo(ChatEventType.TYPING_STOPPED);

        // Sweep when nothing active is a no-op
        typingService.sweepExpiredTypingStates();
        verify(realtimePublisher, org.mockito.Mockito.times(2)).publishToRoom(any(), any(), any());
    }

    @Test
    void sweepDoesNotThrowWhenNothingActive() {
        typingService.sweepExpiredTypingStates();
        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        return new ObjectProvider<>() {
            @Override
            public T getObject() {
                return value;
            }

            @Override
            public T getObject(Object... args) {
                return value;
            }

            @Override
            public T getIfAvailable() {
                return value;
            }

            @Override
            public T getIfUnique() {
                return value;
            }
        };
    }
}
