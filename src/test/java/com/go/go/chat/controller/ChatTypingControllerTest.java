package com.go.go.chat.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.dto.ChatTypingEventData;
import com.go.go.chat.dto.ChatTypingRequest;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.service.ChatTypingServiceImpl;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.ErrorCode;
import com.go.go.exception.BusinessConflictException;
import java.security.Principal;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

@ExtendWith(MockitoExtension.class)
class ChatTypingControllerTest {

    @Mock
    private ChatAccessPolicy chatAccessPolicy;

    @Mock
    private AccountQueryService accountQueryService;

    @Mock
    private ChatRealtimePublisher realtimePublisher;

    private ChatTypingController chatTypingController;
    private UUID roomId;
    private UUID projectId;
    private UUID callerAccountId;
    private Principal callerPrincipal;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<ChatRealtimePublisher> publisherProvider = Mockito.mock(ObjectProvider.class);
        lenient().when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);

        ChatTypingServiceImpl typingService = new ChatTypingServiceImpl(
                chatAccessPolicy,
                accountQueryService,
                Mockito.mock(ObjectProvider.class),
                publisherProvider,
                Mockito.mock(ObjectProvider.class),
                Mockito.mock(ObjectProvider.class),
                Mockito.mock(ObjectProvider.class));

        chatTypingController = new ChatTypingController(typingService);

        roomId = UUID.randomUUID();
        projectId = UUID.randomUUID();
        callerAccountId = UUID.randomUUID();
        callerPrincipal = () -> callerAccountId.toString();

        lenient()
                .when(accountQueryService.findAccountSummariesByIds(Set.of(callerAccountId)))
                .thenReturn(Map.of(
                        callerAccountId,
                        new AccountSummary(callerAccountId, "Khang", "khang@go.test", null, true)));
    }

    @Test
    void handleTyping_broadcastsStartedAndStoppedEventsToAuthorizedGroupRoom() {
        ChatRoomDocument groupRoom = new ChatRoomDocument();
        groupRoom.setId(roomId);
        groupRoom.setProjectId(projectId);
        groupRoom.setRoomType(ChatRoomType.GROUP);

        ChatRoomMemberDocument callerMember = new ChatRoomMemberDocument();
        callerMember.setRoomId(roomId);
        callerMember.setAccountId(callerAccountId);
        callerMember.setRoomRole(ChatRoomRole.MEMBER);
        callerMember.setStatus(ChatMemberStatus.ACTIVE);

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMember, null));

        chatTypingController.handleTyping(new ChatTypingRequest(roomId, true), callerPrincipal);
        chatTypingController.handleTyping(new ChatTypingRequest(roomId, false), callerPrincipal);

        ArgumentCaptor<ChatEventPayload> eventCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher, Mockito.times(2))
                .publishToRoom(eq(roomId), eq(projectId), eventCaptor.capture());

        ChatEventPayload startedEvent = eventCaptor.getAllValues().get(0);
        assertThat(startedEvent.eventType()).isEqualTo(ChatEventType.TYPING_STARTED);
        ChatTypingEventData startedData = (ChatTypingEventData) startedEvent.data();
        assertThat(startedData.accountId()).isEqualTo(callerAccountId);
        assertThat(startedData.displayName()).isEqualTo("Khang");
        assertThat(startedData.typing()).isTrue();

        ChatEventPayload stoppedEvent = eventCaptor.getAllValues().get(1);
        assertThat(stoppedEvent.eventType()).isEqualTo(ChatEventType.TYPING_STOPPED);
        ChatTypingEventData stoppedData = (ChatTypingEventData) stoppedEvent.data();
        assertThat(stoppedData.typing()).isFalse();
    }

    @Test
    void handleTyping_ignoresSelfChatRooms() {
        ChatRoomDocument selfChatRoom = new ChatRoomDocument();
        selfChatRoom.setId(roomId);
        selfChatRoom.setRoomType(ChatRoomType.DM);
        selfChatRoom.setDirectKey(ChatRoomDocument.buildDirectKey(callerAccountId, callerAccountId));

        ChatRoomMemberDocument callerMember = new ChatRoomMemberDocument();
        callerMember.setRoomId(roomId);
        callerMember.setAccountId(callerAccountId);
        callerMember.setStatus(ChatMemberStatus.ACTIVE);

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(selfChatRoom, callerMember, null));

        chatTypingController.handleTyping(new ChatTypingRequest(roomId, true), callerPrincipal);

        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());
    }

    @Test
    void handleTyping_whenRoomArchivedOrDenied_ignoresQuietly() {
        when(chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId))
                .thenThrow(new BusinessConflictException(ErrorCode.GROUP_ARCHIVED, "Archived"));

        chatTypingController.handleTyping(new ChatTypingRequest(roomId, true), callerPrincipal);

        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());
    }
}
