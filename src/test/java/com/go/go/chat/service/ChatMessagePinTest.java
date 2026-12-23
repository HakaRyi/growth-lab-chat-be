package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatMessageResponse;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.enums.ChatSystemEventType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatMessageValidatorImpl;
import com.go.go.chat.repository.ChatMessageReactionRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.ErrorCode;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.ResourceNotFoundException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

@ExtendWith(MockitoExtension.class)
class ChatMessagePinTest {

    @Mock
    private ChatAccessPolicy chatAccessPolicy;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private ChatMessageReactionRepository chatMessageReactionRepository;

    @Mock
    private ChatRoomSequenceRepository chatRoomSequenceRepository;

    @Mock
    private AccountQueryService accountQueryService;

    @Mock
    private ChatRealtimePublisher realtimePublisher;

    @Mock
    private ChatMetrics chatMetrics;

    private ChatMessageServiceImpl chatMessageService;
    private UUID roomId;
    private UUID projectId;
    private UUID callerAccountId;
    private UUID messageId;
    private ChatRoomDocument groupRoom;
    private ChatRoomMemberDocument callerMember;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<ChatRealtimePublisher> publisherProvider = org.mockito.Mockito.mock(ObjectProvider.class);
        lenient().when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);

        chatMessageService = new ChatMessageServiceImpl(
                chatAccessPolicy,
                new ChatMessageValidatorImpl(),
                chatMessageRepository,
                chatMessageReactionRepository,
                chatRoomSequenceRepository,
                new ChatLastActivityService(chatRoomSequenceRepository),
                accountQueryService,
                publisherProvider,
                chatMetrics,
                null,
                null,
                null,
                null);

        roomId = UUID.randomUUID();
        projectId = UUID.randomUUID();
        callerAccountId = UUID.randomUUID();
        messageId = UUID.randomUUID();

        groupRoom = new ChatRoomDocument();
        groupRoom.setId(roomId);
        groupRoom.setProjectId(projectId);
        groupRoom.setRoomType(ChatRoomType.GROUP);

        callerMember = new ChatRoomMemberDocument();
        callerMember.setRoomId(roomId);
        callerMember.setAccountId(callerAccountId);
        callerMember.setRoomRole(ChatRoomRole.MEMBER);
        callerMember.setStatus(ChatMemberStatus.ACTIVE);
        callerMember.setVisibleFromSeq(0L);

        lenient()
                .when(chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMember, null));
        lenient()
                .when(chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMember, null));
        lenient()
                .when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(
                        callerAccountId,
                        new AccountSummary(callerAccountId, "Khang", "khang@go.test", null, true)));
        lenient()
                .when(chatMessageReactionRepository.findByRoomIdAndMessageId(any(), any()))
                .thenReturn(List.of());
    }

    @Test
    void pinMessage_pinsActiveMessageAndBroadcastsEvent() {
        ChatMessageDocument activeMessage = buildMessage(10L, "Important deadline");
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(activeMessage));
        when(chatMessageRepository.countByRoomIdAndPinnedAtIsNotNullAndRevokedAtIsNull(roomId)).thenReturn(2L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChatMessageResponse response = chatMessageService.pinMessage(roomId, messageId, callerAccountId);

        assertThat(response.pinnedAt()).isNotNull();
        assertThat(response.pinnedBy()).isEqualTo(callerAccountId);

        ArgumentCaptor<ChatEventPayload> eventCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToRoom(eq(roomId), eq(projectId), eventCaptor.capture());
        assertThat(eventCaptor.getValue().eventType()).isEqualTo(ChatEventType.MESSAGE_PINNED);
    }

    @Test
    void pinMessage_whenAlreadyPinned_returnsIdempotentlyWithoutRebroadcast() {
        ChatMessageDocument alreadyPinned = buildMessage(10L, "Already pinned");
        Instant originalPinnedAt = Instant.now().minusSeconds(30);
        alreadyPinned.setPinnedAt(originalPinnedAt);
        alreadyPinned.setPinnedBy(callerAccountId);
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(alreadyPinned));

        ChatMessageResponse response = chatMessageService.pinMessage(roomId, messageId, callerAccountId);

        assertThat(response.pinnedAt()).isEqualTo(originalPinnedAt);
        verify(chatMessageRepository, never()).save(any());
        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());
    }

    @Test
    void pinMessage_whenRoomHasFivePinnedMessages_throwsPinLimitReached() {
        ChatMessageDocument sixthMessage = buildMessage(15L, "Sixth message");
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(sixthMessage));
        when(chatMessageRepository.countByRoomIdAndPinnedAtIsNotNullAndRevokedAtIsNull(roomId)).thenReturn(5L);

        assertThatThrownBy(() -> chatMessageService.pinMessage(roomId, messageId, callerAccountId))
                .isInstanceOf(BusinessConflictException.class)
                .satisfies(ex -> assertThat(((BusinessConflictException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PIN_LIMIT_REACHED));
        verify(chatMessageRepository, never()).save(any());
    }

    @Test
    void pinMessage_whenMessageRevoked_throwsMessageAlreadyRevoked() {
        ChatMessageDocument revokedMessage = buildMessage(11L, null);
        revokedMessage.setRevokedAt(Instant.now());
        revokedMessage.setRevokedBy(callerAccountId);
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(revokedMessage));

        assertThatThrownBy(() -> chatMessageService.pinMessage(roomId, messageId, callerAccountId))
                .isInstanceOf(BusinessConflictException.class)
                .satisfies(ex -> assertThat(((BusinessConflictException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.MESSAGE_ALREADY_REVOKED));
    }

    @Test
    void pinMessage_whenSystemMessage_throwsValidationFailed() {
        ChatMessageDocument systemMessage = buildMessage(12L, "MEMBER_ADDED");
        systemMessage.setSystemEventType(ChatSystemEventType.MEMBER_ADDED);
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(systemMessage));

        assertThatThrownBy(() -> chatMessageService.pinMessage(roomId, messageId, callerAccountId))
                .isInstanceOf(BusinessConflictException.class)
                .satisfies(ex -> assertThat(((BusinessConflictException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    @Test
    void pinMessage_whenRoomArchived_propagatesConflictFromPolicy() {
        when(chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId))
                .thenThrow(new BusinessConflictException(ErrorCode.GROUP_ARCHIVED, "Group is archived"));

        assertThatThrownBy(() -> chatMessageService.pinMessage(roomId, messageId, callerAccountId))
                .isInstanceOf(BusinessConflictException.class)
                .satisfies(ex -> assertThat(((BusinessConflictException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.GROUP_ARCHIVED));
    }

    @Test
    void pinMessage_whenBeforeVisibleFromSeqOrHidden_throwsNotFound() {
        callerMember.setVisibleFromSeq(10L);
        ChatMessageDocument olderMessage = buildMessage(8L, "Old message");
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(olderMessage));

        assertThatThrownBy(() -> chatMessageService.pinMessage(roomId, messageId, callerAccountId))
                .isInstanceOf(ResourceNotFoundException.class);

        ChatMessageDocument hiddenMessage = buildMessage(15L, "Hidden message");
        hiddenMessage.setHiddenByAccountIds(Set.of(callerAccountId));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(hiddenMessage));

        assertThatThrownBy(() -> chatMessageService.pinMessage(roomId, messageId, callerAccountId))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void unpinMessage_clearsPinMetadataAndBroadcastsEvent() {
        ChatMessageDocument pinnedMessage = buildMessage(10L, "Pinned note");
        pinnedMessage.setPinnedAt(Instant.now());
        pinnedMessage.setPinnedBy(callerAccountId);
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(pinnedMessage));
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChatMessageResponse response = chatMessageService.unpinMessage(roomId, messageId, callerAccountId);

        assertThat(response.pinnedAt()).isNull();
        assertThat(response.pinnedBy()).isNull();

        ArgumentCaptor<ChatEventPayload> eventCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToRoom(eq(roomId), eq(projectId), eventCaptor.capture());
        assertThat(eventCaptor.getValue().eventType()).isEqualTo(ChatEventType.MESSAGE_UNPINNED);
    }

    @Test
    void revokeMessage_whenPinned_automaticallyUnpinsAndBroadcastsBothEvents() {
        ChatMessageDocument pinnedMessage = buildMessage(10L, "To be revoked");
        pinnedMessage.setPinnedAt(Instant.now());
        pinnedMessage.setPinnedBy(callerAccountId);
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(pinnedMessage));
        when(chatAccessPolicy.requireCanRevokeMessage(roomId, pinnedMessage, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMember, null));
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChatMessageResponse response = chatMessageService.revokeMessage(roomId, messageId, callerAccountId);

        assertThat(response.revoked()).isTrue();
        assertThat(response.pinnedAt()).isNull();
        assertThat(response.pinnedBy()).isNull();
        assertThat(pinnedMessage.getPinnedAt()).isNull();
        assertThat(pinnedMessage.getPinnedBy()).isNull();

        ArgumentCaptor<ChatEventPayload> eventCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher, org.mockito.Mockito.times(2))
                .publishToRoom(eq(roomId), eq(projectId), eventCaptor.capture());
        assertThat(eventCaptor.getAllValues())
                .extracting(ChatEventPayload::eventType)
                .containsExactly(ChatEventType.MESSAGE_REVOKED, ChatEventType.MESSAGE_UNPINNED);
    }

    @Test
    void listPinnedMessages_passesVisibleFromSeqAndCallerToRepository() {
        callerMember.setVisibleFromSeq(5L);
        ChatMessageDocument pinnedMessage = buildMessage(9L, "Visible pinned");
        pinnedMessage.setPinnedAt(Instant.now());
        pinnedMessage.setPinnedBy(callerAccountId);
        when(chatMessageRepository.findVisiblePinnedMessages(roomId, 5L, callerAccountId))
                .thenReturn(List.of(pinnedMessage));
        when(chatMessageReactionRepository.findByRoomIdAndMessageIdIn(roomId, List.of(messageId)))
                .thenReturn(List.of());

        List<ChatMessageResponse> responses = chatMessageService.listPinnedMessages(roomId, callerAccountId);

        assertThat(responses).hasSize(1);
        assertThat(responses.getFirst().content()).isEqualTo("Visible pinned");
        assertThat(responses.getFirst().pinnedBy()).isEqualTo(callerAccountId);
    }

    private ChatMessageDocument buildMessage(long seq, String content) {
        ChatMessageDocument chatMessage = new ChatMessageDocument();
        chatMessage.setId(messageId);
        chatMessage.setRoomId(roomId);
        chatMessage.setProjectId(projectId);
        chatMessage.setSenderAccountId(callerAccountId);
        chatMessage.setSeq(seq);
        chatMessage.setClientMessageId(UUID.randomUUID());
        chatMessage.setContent(content);
        chatMessage.setCreatedAt(Instant.now());
        return chatMessage;
    }
}
