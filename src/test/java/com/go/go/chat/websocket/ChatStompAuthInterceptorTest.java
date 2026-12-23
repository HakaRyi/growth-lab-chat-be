package com.go.go.chat.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccessTokenAuthenticator;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

class ChatStompAuthInterceptorTest {

    private AccessTokenAuthenticator accessTokenAuthenticator;
    private ChatRoomMemberRepository memberRepository;
    private ChatRealtimePublisher realtimePublisher;
    private ChatSessionRegistryImpl sessionRegistry;
    private SimpleMeterRegistry meterRegistry;
    private ChatStompAuthInterceptor interceptor;

    private final UUID accountId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID roomId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        accessTokenAuthenticator = mock(AccessTokenAuthenticator.class);
        memberRepository = mock(ChatRoomMemberRepository.class);
        realtimePublisher = mock(ChatRealtimePublisher.class);
        sessionRegistry = ChatSessionRegistryImpl.forTesting(realtimePublisher);
        meterRegistry = new SimpleMeterRegistry();
        interceptor = new ChatStompAuthInterceptor(
                accessTokenAuthenticator, memberRepository, sessionRegistry, new ChatMetrics(meterRegistry));
    }

    @Test
    void connectAuthenticatesViaAuthContractAndTracksReconnectMetric() {
        when(accessTokenAuthenticator.authenticateAccessToken("Bearer valid.jwt"))
                .thenReturn(Optional.of(accountId));

        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setSessionId("sess-1");
        accessor.setNativeHeader("Authorization", "Bearer valid.jwt");
        accessor.setNativeHeader("x-reconnect", "true");
        accessor.setLeaveMutable(true);

        Message<?> result = interceptor.preSend(
                MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders()),
                mock(MessageChannel.class));

        StompHeaderAccessor out = StompHeaderAccessor.wrap(result);
        assertThat(out.getUser()).isNotNull();
        assertThat(out.getUser().getName()).isEqualTo(accountId.toString());
        assertThat(sessionRegistry.getActiveSessionIds(accountId)).containsExactly("sess-1");
        assertThat(meterRegistry.get("chat.ws.reconnect.count").counter().count()).isEqualTo(1.0);
    }

    @Test
    void connectRejectsInvalidOrMissingBearerToken() {
        when(accessTokenAuthenticator.authenticateAccessToken("Bearer bad.jwt")).thenReturn(Optional.empty());

        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setSessionId("sess-2");
        accessor.setNativeHeader("Authorization", "Bearer bad.jwt");
        Message<?> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(msg, mock(MessageChannel.class)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void subscribeAllowsActiveMemberAndBlocksNonMember() {
        ChatRoomMemberDocument active = new ChatRoomMemberDocument();
        active.setRoomId(roomId);
        active.setAccountId(accountId);
        active.setStatus(ChatMemberStatus.ACTIVE);
        when(memberRepository.findByRoomIdAndAccountId(roomId, accountId)).thenReturn(Optional.of(active));

        StompHeaderAccessor allowedAccessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        allowedAccessor.setSessionId("sess-1");
        allowedAccessor.setUser(new UsernamePasswordAuthenticationToken(accountId.toString(), null));
        allowedAccessor.setDestination("/topic/projects." + projectId + ".rooms." + roomId);

        interceptor.preSend(
                MessageBuilder.createMessage(new byte[0], allowedAccessor.getMessageHeaders()),
                mock(MessageChannel.class));
        verify(memberRepository).findByRoomIdAndAccountId(roomId, accountId);

        UUID forbiddenRoomId = UUID.randomUUID();
        when(memberRepository.findByRoomIdAndAccountId(forbiddenRoomId, accountId)).thenReturn(Optional.empty());
        StompHeaderAccessor blockedAccessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        blockedAccessor.setSessionId("sess-1");
        blockedAccessor.setUser(new UsernamePasswordAuthenticationToken(accountId.toString(), null));
        blockedAccessor.setDestination("/topic/projects." + projectId + ".rooms." + forbiddenRoomId);
        Message<?> blockedMsg = MessageBuilder.createMessage(new byte[0], blockedAccessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(blockedMsg, mock(MessageChannel.class)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void disconnectRemovesSessionFromRegistry() {
        sessionRegistry.registerSession(accountId, "sess-9");

        StompHeaderAccessor disconnect = StompHeaderAccessor.create(StompCommand.DISCONNECT);
        disconnect.setSessionId("sess-9");
        disconnect.setUser(new UsernamePasswordAuthenticationToken(accountId.toString(), null));

        interceptor.preSend(
                MessageBuilder.createMessage(new byte[0], disconnect.getMessageHeaders()),
                mock(MessageChannel.class));

        assertThat(sessionRegistry.getActiveSessionIds(accountId)).isEmpty();
    }
}
