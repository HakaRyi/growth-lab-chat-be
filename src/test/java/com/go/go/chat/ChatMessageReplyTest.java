package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.dto.ChatMessagePageResponse;
import com.go.go.chat.dto.SendChatMessageRequest;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatMessageValidator;
import com.go.go.chat.repository.ChatMessageReactionRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.service.ChatLastActivityService;
import com.go.go.chat.service.ChatMessageService;
import com.go.go.chat.service.ChatMessageService.SendMessageResult;
import com.go.go.chat.service.ChatMessageServiceImpl;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.ErrorCode;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.ResourceNotFoundException;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;

@ExtendWith(MockitoExtension.class)
class ChatMessageReplyTest {

    @Mock
    private ChatAccessPolicy chatAccessPolicy;

    @Mock
    private ChatMessageValidator chatMessageValidator;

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

    private ChatMessageService service;
    private UUID roomId;
    private UUID callerId;
    private UUID peerId;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<ChatRealtimePublisher> publisherProvider = mock(ObjectProvider.class);
        lenient().when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);
        lenient().when(chatMessageReactionRepository.findByRoomIdAndMessageIdIn(any(), any())).thenReturn(List.of());
        lenient().when(chatMessageReactionRepository.findByRoomIdAndMessageId(any(), any())).thenReturn(List.of());

        service = new ChatMessageServiceImpl(
                chatAccessPolicy,
                chatMessageValidator,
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
        callerId = UUID.randomUUID();
        peerId = UUID.randomUUID();
    }

    @Test
    void sendMessage_withValidReplyTarget_persistsReplyIdAndReturnsTruncatedPreview() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument member = activeMember(null);
        UUID targetId = UUID.randomUUID();
        UUID clientMsgId = UUID.randomUUID();
        String longOriginal = "A".repeat(200);

        ChatMessageDocument original = messageDoc(targetId, peerId, 3L, longOriginal, null, null);

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
        when(chatMessageValidator.validateAndNormalizeContent("Reply text")).thenReturn("Reply text");
        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, clientMsgId))
                .thenReturn(Optional.empty());
        when(chatMessageRepository.findByIdAndRoomId(targetId, roomId)).thenReturn(Optional.of(original));
        when(chatRoomSequenceRepository.nextSequence(roomId)).thenReturn(4L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(
                        callerId, new AccountSummary(callerId, "Khang", "k@go.local", null, true),
                        peerId, new AccountSummary(peerId, "Vinh", "v@go.local", null, true)));

        SendMessageResult result = service.sendMessage(
                roomId, callerId, new SendChatMessageRequest(clientMsgId, "Reply text", targetId));

        assertThat(result.created()).isTrue();
        assertThat(result.message().replyTo()).isNotNull();
        assertThat(result.message().replyTo().messageId()).isEqualTo(targetId);
        assertThat(result.message().replyTo().seq()).isEqualTo(3L);
        assertThat(result.message().replyTo().senderDisplayName()).isEqualTo("Vinh");
        assertThat(result.message().replyTo().revoked()).isFalse();
        assertThat(result.message().replyTo().contentPreview()).isEqualTo("A".repeat(160) + "…");

        verify(realtimePublisher).publishToRoom(eq(roomId), eq(null), any(ChatEventPayload.class));
    }

    @Test
    void sendMessage_rejectsMissingOrHiddenReplyTargetWith404_andRevokedWith409() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument member = activeMember(5L);
        UUID missingId = UUID.randomUUID();
        UUID hiddenId = UUID.randomUUID();
        UUID revokedId = UUID.randomUUID();
        UUID clientMsgId = UUID.randomUUID();

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
        when(chatMessageValidator.validateAndNormalizeContent("Reply")).thenReturn("Reply");
        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, clientMsgId))
                .thenReturn(Optional.empty());

        when(chatMessageRepository.findByIdAndRoomId(missingId, roomId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.sendMessage(
                        roomId, callerId, new SendChatMessageRequest(clientMsgId, "Reply", missingId)))
                .isInstanceOf(ResourceNotFoundException.class);

        when(chatMessageRepository.findByIdAndRoomId(hiddenId, roomId))
                .thenReturn(Optional.of(messageDoc(hiddenId, peerId, 5L, "Hidden", null, null)));
        assertThatThrownBy(() -> service.sendMessage(
                        roomId, callerId, new SendChatMessageRequest(clientMsgId, "Reply", hiddenId)))
                .isInstanceOf(ResourceNotFoundException.class);

        when(chatMessageRepository.findByIdAndRoomId(revokedId, roomId))
                .thenReturn(Optional.of(messageDoc(revokedId, peerId, 7L, "Old", null, Instant.now())));
        assertThatThrownBy(() -> service.sendMessage(
                        roomId, callerId, new SendChatMessageRequest(clientMsgId, "Reply", revokedId)))
                .isInstanceOf(BusinessConflictException.class)
                .satisfies(ex -> assertThat(((BusinessConflictException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.MESSAGE_ALREADY_REVOKED));

        verify(chatRoomSequenceRepository, never()).nextSequence(any());
    }

    @Test
    void getMessages_batchLoadsReplyPreviews_andMasksRevokedOriginalContent() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument member = activeMember(null);
        UUID originalId = UUID.randomUUID();
        UUID replyId = UUID.randomUUID();

        ChatMessageDocument revokedOriginal = messageDoc(originalId, peerId, 1L, "Secret", null, Instant.now());
        ChatMessageDocument replyMsg = messageDoc(replyId, callerId, 2L, "Following up", originalId, null);

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
        when(chatMessageValidator.validateAndResolvePageLimit(null, null, 20)).thenReturn(20);
        when(chatMessageRepository.findVisibleLatestByRoomId(roomId, callerId, PageRequest.of(0, 20)))
                .thenReturn(new SliceImpl<>(List.of(replyMsg, revokedOriginal)));
        when(chatMessageRepository.findByRoomIdAndIdIn(eq(roomId), any()))
                .thenReturn(List.of(revokedOriginal));
        when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(
                        callerId, new AccountSummary(callerId, "Khang", "k@go.local", null, true),
                        peerId, new AccountSummary(peerId, "Vinh", "v@go.local", null, true)));

        ChatMessagePageResponse page = service.getMessages(roomId, callerId, null, null, 20);

        assertThat(page.items()).hasSize(2);
        assertThat(page.items().get(1).replyTo()).isNotNull();
        assertThat(page.items().get(1).replyTo().messageId()).isEqualTo(originalId);
        assertThat(page.items().get(1).replyTo().revoked()).isTrue();
        assertThat(page.items().get(1).replyTo().contentPreview()).isNull();
    }

    private ChatRoomDocument dmRoom() {
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setRoomType(ChatRoomType.DM);
        room.setDirectKey(ChatRoomDocument.buildDirectKey(callerId, peerId));
        return room;
    }

    private ChatRoomMemberDocument activeMember(Long visibleFromSeq) {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setId(UUID.randomUUID());
        member.setRoomId(roomId);
        member.setAccountId(callerId);
        member.setRoomRole(ChatRoomRole.MEMBER);
        member.setStatus(ChatMemberStatus.ACTIVE);
        member.setVisibleFromSeq(visibleFromSeq);
        return member;
    }

    private ChatMessageDocument messageDoc(
            UUID id, UUID senderId, long seq, String content, UUID replyToId, Instant revokedAt) {
        ChatMessageDocument doc = new ChatMessageDocument();
        doc.setId(id);
        doc.setRoomId(roomId);
        doc.setSenderAccountId(senderId);
        doc.setSeq(seq);
        doc.setClientMessageId(UUID.randomUUID());
        doc.setContent(content);
        doc.setReplyToMessageId(replyToId);
        doc.setRevokedAt(revokedAt);
        doc.setCreatedAt(Instant.now());
        return doc;
    }
}
