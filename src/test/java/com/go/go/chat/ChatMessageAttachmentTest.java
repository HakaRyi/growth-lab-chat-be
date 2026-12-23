package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatAttachmentSummaryResponse;
import com.go.go.chat.contract.ChatMessageResponse;
import com.go.go.chat.dto.SendChatMessageRequest;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatAttachmentMediaKind;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatMessageValidatorImpl;
import com.go.go.chat.repository.ChatMessageReactionRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.service.ChatAttachmentService;
import com.go.go.chat.service.ChatLastActivityService;
import com.go.go.chat.service.ChatMessageService;
import com.go.go.chat.service.ChatMessageService.SendMessageResult;
import com.go.go.chat.service.ChatMessageServiceImpl;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

@ExtendWith(MockitoExtension.class)
class ChatMessageAttachmentTest {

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

    @Mock
    private ChatAttachmentService chatAttachmentService;

    private ChatMessageService chatMessageService;
    private UUID roomId;
    private UUID callerAccountId;
    private AuthorizedRoomContext dmContext;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<ChatRealtimePublisher> publisherProvider = mockProvider(realtimePublisher);
        ObjectProvider<ChatAttachmentService> attachmentProvider = mockProvider(chatAttachmentService);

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
                attachmentProvider,
                null);

        roomId = UUID.randomUUID();
        callerAccountId = UUID.randomUUID();

        ChatRoomDocument chatRoom = new ChatRoomDocument();
        chatRoom.setId(roomId);
        chatRoom.setRoomType(ChatRoomType.DM);

        ChatRoomMemberDocument membership = new ChatRoomMemberDocument();
        membership.setRoomId(roomId);
        membership.setAccountId(callerAccountId);
        membership.setRoomRole(ChatRoomRole.MEMBER);
        membership.setStatus(ChatMemberStatus.ACTIVE);

        dmContext = new AuthorizedRoomContext(chatRoom, membership, null);
        lenient().when(chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId)).thenReturn(dmContext);
        lenient()
                .when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(
                        callerAccountId,
                        new AccountSummary(callerAccountId, "Tester", "tester@go.test", null, true)));
    }

    @Test
    void sendMessage_allowsImageOnlyMessageWithoutTextAndAttachesFiles() {
        UUID clientMessageId = UUID.randomUUID();
        UUID attachmentId = UUID.randomUUID();
        ChatAttachmentSummaryResponse summary = new ChatAttachmentSummaryResponse(
                attachmentId, "screenshot.webp", "image/webp", ChatAttachmentMediaKind.IMAGE, 42_000L);

        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, clientMessageId))
                .thenReturn(Optional.empty());
        when(chatAttachmentService.attachToTarget(
                        eq(roomId),
                        eq(callerAccountId),
                        eq(ChatAttachmentTargetType.MESSAGE),
                        any(UUID.class),
                        eq(List.of(attachmentId))))
                .thenReturn(List.of(summary));
        when(chatRoomSequenceRepository.nextSequence(roomId)).thenReturn(1L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SendMessageResult result = chatMessageService.sendMessage(
                roomId,
                callerAccountId,
                new SendChatMessageRequest(clientMessageId, "   ", null, List.of(attachmentId), null, null));

        assertThat(result.created()).isTrue();
        assertThat(result.message().content()).isNull();
        assertThat(result.message().attachments()).containsExactly(summary);
    }

    @Test
    void sendMessage_idempotentRetryReturnsExistingMessageWithoutReattaching() {
        UUID clientMessageId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        UUID attachmentId = UUID.randomUUID();
        ChatMessageDocument existingMessage = new ChatMessageDocument();
        existingMessage.setId(messageId);
        existingMessage.setRoomId(roomId);
        existingMessage.setSenderAccountId(callerAccountId);
        existingMessage.setSeq(5L);
        existingMessage.setClientMessageId(clientMessageId);
        existingMessage.setAttachmentIds(List.of(attachmentId));
        existingMessage.setCreatedAt(Instant.now());

        ChatAttachmentSummaryResponse summary = new ChatAttachmentSummaryResponse(
                attachmentId, "photo.webp", "image/webp", ChatAttachmentMediaKind.IMAGE, 25_000L);

        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, clientMessageId))
                .thenReturn(Optional.of(existingMessage));
        when(chatAttachmentService.findSummariesByTargets(ChatAttachmentTargetType.MESSAGE, List.of(messageId)))
                .thenReturn(Map.of(messageId, List.of(summary)));

        SendMessageResult result = chatMessageService.sendMessage(
                roomId,
                callerAccountId,
                new SendChatMessageRequest(clientMessageId, null, null, List.of(attachmentId), null, null));

        assertThat(result.created()).isFalse();
        assertThat(result.message().attachments()).containsExactly(summary);
        verify(chatAttachmentService, never()).attachToTarget(any(), any(), any(), any(), any());
    }

    @Test
    void revokeMessage_marksTargetAttachmentsDeletedAndHidesAttachmentsInResponse() {
        UUID messageId = UUID.randomUUID();
        ChatMessageDocument existingMessage = new ChatMessageDocument();
        existingMessage.setId(messageId);
        existingMessage.setRoomId(roomId);
        existingMessage.setSenderAccountId(callerAccountId);
        existingMessage.setSeq(3L);
        existingMessage.setAttachmentIds(List.of(UUID.randomUUID()));
        existingMessage.setCreatedAt(Instant.now());

        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(existingMessage));
        when(chatAccessPolicy.requireCanRevokeMessage(roomId, existingMessage, callerAccountId))
                .thenReturn(dmContext);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChatMessageResponse revokedResponse =
                chatMessageService.revokeMessage(roomId, messageId, callerAccountId);

        assertThat(revokedResponse.revoked()).isTrue();
        assertThat(revokedResponse.attachments()).isEmpty();
        verify(chatAttachmentService).markDeletedByTarget(ChatAttachmentTargetType.MESSAGE, messageId);
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> mockProvider(T instance) {
        ObjectProvider<T> provider = org.mockito.Mockito.mock(ObjectProvider.class);
        lenient().when(provider.getIfAvailable()).thenReturn(instance);
        return provider;
    }
}
