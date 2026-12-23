package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.dto.ChatMessagePageResponse;
import com.go.go.chat.dto.ChatMessageReactionChangedEvent;
import com.go.go.chat.dto.ChatMessageReactionResponse;
import com.go.go.chat.dto.PutChatMessageReactionRequest;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatMessageReactionDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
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
import com.go.go.chat.service.ChatMessageReactionService;
import com.go.go.chat.service.ChatMessageReactionServiceImpl;
import com.go.go.chat.service.ChatMessageService;
import com.go.go.chat.service.ChatMessageServiceImpl;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.ErrorCode;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.FieldValidationException;
import com.go.go.exception.ResourceNotFoundException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;

@ExtendWith(MockitoExtension.class)
class ChatMessageReactionTest {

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

    private ChatMessageReactionService reactionService;
    private ChatMessageService messageService;

    private UUID roomId;
    private UUID messageId;
    private UUID callerId;
    private UUID peerId;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<ChatRealtimePublisher> publisherProvider = mock(ObjectProvider.class);
        lenient().when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);

        reactionService = new ChatMessageReactionServiceImpl(
                chatAccessPolicy,
                chatMessageRepository,
                chatMessageReactionRepository,
                publisherProvider,
                chatMetrics);

        messageService = new ChatMessageServiceImpl(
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
        messageId = UUID.randomUUID();
        callerId = UUID.randomUUID();
        peerId = UUID.randomUUID();
    }

    @Test
    void putReaction_createsNewReactionAndBroadcastsWsEvent() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument member = activeMember(null);
        ChatMessageDocument message = activeMessage(messageId, 5L);

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(message));
        when(chatMessageReactionRepository.findByMessageIdAndAccountId(messageId, callerId))
                .thenReturn(Optional.empty());
        when(chatMessageReactionRepository.save(any(ChatMessageReactionDocument.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(chatMessageReactionRepository.findByRoomIdAndMessageId(roomId, messageId))
                .thenReturn(List.of(reactionDoc(callerId, messageId, "❤️")));

        ChatMessageReactionResponse response = reactionService.putReaction(
                roomId, messageId, callerId, new PutChatMessageReactionRequest("❤️"));

        assertThat(response.messageId()).isEqualTo(messageId);
        assertThat(response.roomId()).isEqualTo(roomId);
        assertThat(response.myReaction()).isEqualTo("❤️");
        assertThat(response.reactionCounts()).containsExactlyEntriesOf(Map.of("❤️", 1L));

        ArgumentCaptor<ChatEventPayload> captor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToRoom(eq(roomId), eq(null), captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(ChatEventType.MESSAGE_REACTION_CHANGED);
        ChatMessageReactionChangedEvent event =
                (ChatMessageReactionChangedEvent) captor.getValue().data();
        assertThat(event.actorAccountId()).isEqualTo(callerId);
        assertThat(event.reactionType()).isEqualTo("❤️");
        assertThat(event.reactionCounts()).containsExactlyEntriesOf(Map.of("❤️", 1L));
    }

    @Test
    void putReaction_sameTypeIsIdempotentAndDoesNotBroadcast() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument member = activeMember(null);
        ChatMessageDocument message = activeMessage(messageId, 5L);
        ChatMessageReactionDocument existing = reactionDoc(callerId, messageId, "👍");

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(message));
        when(chatMessageReactionRepository.findByMessageIdAndAccountId(messageId, callerId))
                .thenReturn(Optional.of(existing));
        when(chatMessageReactionRepository.findByRoomIdAndMessageId(roomId, messageId))
                .thenReturn(List.of(existing));

        ChatMessageReactionResponse response = reactionService.putReaction(
                roomId, messageId, callerId, new PutChatMessageReactionRequest("👍"));

        assertThat(response.myReaction()).isEqualTo("👍");
        assertThat(response.reactionCounts()).containsExactlyEntriesOf(Map.of("👍", 1L));
        verify(chatMessageReactionRepository, never()).save(any());
        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());
    }

    @Test
    void putReaction_differentTypeSwitchesReactionAndUpdatesCounts() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument member = activeMember(null);
        ChatMessageDocument message = activeMessage(messageId, 5L);
        ChatMessageReactionDocument existing = reactionDoc(callerId, messageId, "👍");

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(message));
        when(chatMessageReactionRepository.findByMessageIdAndAccountId(messageId, callerId))
                .thenReturn(Optional.of(existing));
        when(chatMessageReactionRepository.save(any(ChatMessageReactionDocument.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(chatMessageReactionRepository.findByRoomIdAndMessageId(roomId, messageId))
                .thenReturn(List.of(
                        reactionDoc(callerId, messageId, "😂"),
                        reactionDoc(peerId, messageId, "👍")));

        ChatMessageReactionResponse response = reactionService.putReaction(
                roomId, messageId, callerId, new PutChatMessageReactionRequest("😂"));

        assertThat(existing.getReactionType()).isEqualTo("😂");
        assertThat(response.myReaction()).isEqualTo("😂");
        assertThat(response.reactionCounts())
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        "👍", 1L,
                        "😂", 1L));
        verify(realtimePublisher).publishToRoom(eq(roomId), eq(null), any());
    }

    @Test
    void putReaction_acceptsExtendedCatalogEmojiAndNormalizesLegacyCodes() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument member = activeMember(null);
        ChatMessageDocument message = activeMessage(messageId, 5L);

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(message));
        when(chatMessageReactionRepository.findByMessageIdAndAccountId(messageId, callerId))
                .thenReturn(Optional.empty());
        when(chatMessageReactionRepository.save(any(ChatMessageReactionDocument.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(chatMessageReactionRepository.findByRoomIdAndMessageId(roomId, messageId))
                .thenReturn(List.of(
                        reactionDoc(callerId, messageId, "🔥"),
                        reactionDoc(peerId, messageId, "LIKE")));

        ChatMessageReactionResponse fireResponse = reactionService.putReaction(
                roomId, messageId, callerId, new PutChatMessageReactionRequest("🔥"));

        assertThat(fireResponse.myReaction()).isEqualTo("🔥");
        assertThat(fireResponse.reactionCounts()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "🔥", 1L,
                "👍", 1L));

        ChatMessageReactionResponse legacyResponse = reactionService.putReaction(
                roomId, messageId, callerId, new PutChatMessageReactionRequest("HEART"));
        assertThat(legacyResponse.myReaction()).isEqualTo("❤️");
    }

    @Test
    void putReaction_unsupportedEmoji_throwsValidationException() {
        assertThatThrownBy(() -> reactionService.putReaction(
                        roomId, messageId, callerId, new PutChatMessageReactionRequest("<script>")))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    void removeReaction_deletesExistingAndBroadcastsNullType_andIsIdempotentWhenAbsent() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument member = activeMember(null);
        ChatMessageDocument message = activeMessage(messageId, 5L);

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(message));
        when(chatMessageReactionRepository.deleteByMessageIdAndAccountId(messageId, callerId))
                .thenReturn(1L)
                .thenReturn(0L);
        when(chatMessageReactionRepository.findByRoomIdAndMessageId(roomId, messageId))
                .thenReturn(List.of());

        ChatMessageReactionResponse first = reactionService.removeReaction(roomId, messageId, callerId);
        assertThat(first.myReaction()).isNull();
        assertThat(first.reactionCounts()).isEmpty();

        ArgumentCaptor<ChatEventPayload> captor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher, times(1)).publishToRoom(eq(roomId), eq(null), captor.capture());
        ChatMessageReactionChangedEvent event =
                (ChatMessageReactionChangedEvent) captor.getValue().data();
        assertThat(event.reactionType()).isNull();
        assertThat(event.reactionCounts()).isEmpty();

        ChatMessageReactionResponse second = reactionService.removeReaction(roomId, messageId, callerId);
        assertThat(second.myReaction()).isNull();
        verify(realtimePublisher, times(1)).publishToRoom(any(), any(), any());
    }

    @Test
    void reactToRevokedMessage_throwsConflictForBothPutAndDelete() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument member = activeMember(null);
        ChatMessageDocument revoked = activeMessage(messageId, 5L);
        revoked.setRevokedAt(Instant.now());
        revoked.setRevokedBy(peerId);

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(revoked));

        assertThatThrownBy(() -> reactionService.putReaction(
                        roomId, messageId, callerId, new PutChatMessageReactionRequest("😮")))
                .isInstanceOf(BusinessConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MESSAGE_ALREADY_REVOKED);

        assertThatThrownBy(() -> reactionService.removeReaction(roomId, messageId, callerId))
                .isInstanceOf(BusinessConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MESSAGE_ALREADY_REVOKED);
    }

    @Test
    void reactToMissingOrInvisibleMessage_throwsNotFound() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument member = activeMember(10L);
        ChatMessageDocument hidden = activeMessage(messageId, 8L);

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(hidden));

        assertThatThrownBy(() -> reactionService.putReaction(
                        roomId, messageId, callerId, new PutChatMessageReactionRequest("😢")))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getMessages_batchesReactionCountsAndMasksRevokedMessageReactions() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument member = activeMember(null);
        UUID activeId = UUID.randomUUID();
        UUID revokedId = UUID.randomUUID();

        ChatMessageDocument activeMsg = activeMessage(activeId, 1L);
        ChatMessageDocument revokedMsg = activeMessage(revokedId, 2L);
        revokedMsg.setRevokedAt(Instant.now());
        revokedMsg.setRevokedBy(peerId);

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, member, null));
        when(chatMessageValidator.validateAndResolvePageLimit(null, null, 20)).thenReturn(20);
        when(chatMessageRepository.findVisibleLatestByRoomId(roomId, callerId, PageRequest.of(0, 20)))
                .thenReturn(new SliceImpl<>(List.of(revokedMsg, activeMsg)));
        when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(callerId, new AccountSummary(callerId, "Khang", "k@go.local", null, true)));
        when(chatMessageReactionRepository.findByRoomIdAndMessageIdIn(eq(roomId), eq(List.of(activeId))))
                .thenReturn(List.of(
                        reactionDoc(callerId, activeId, "ANGRY"),
                        reactionDoc(peerId, activeId, "👍")));

        ChatMessagePageResponse page = messageService.getMessages(roomId, callerId, null, null, 20);

        verify(chatMessageReactionRepository, times(1)).findByRoomIdAndMessageIdIn(eq(roomId), eq(List.of(activeId)));
        assertThat(page.items()).hasSize(2);
        assertThat(page.items().get(0).myReaction()).isEqualTo("😡");
        assertThat(page.items().get(0).reactionCounts())
                .containsExactlyInAnyOrderEntriesOf(Map.of(
                        "👍", 1L,
                        "😡", 1L));
        assertThat(page.items().get(1).revoked()).isTrue();
        assertThat(page.items().get(1).reactionCounts()).isEmpty();
        assertThat(page.items().get(1).myReaction()).isNull();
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

    private ChatMessageDocument activeMessage(UUID id, long seq) {
        ChatMessageDocument doc = new ChatMessageDocument();
        doc.setId(id);
        doc.setRoomId(roomId);
        doc.setSenderAccountId(callerId);
        doc.setSeq(seq);
        doc.setClientMessageId(UUID.randomUUID());
        doc.setContent("Hello");
        doc.setCreatedAt(Instant.now());
        return doc;
    }

    private ChatMessageReactionDocument reactionDoc(UUID accountId, UUID msgId, String reactionType) {
        ChatMessageReactionDocument doc = new ChatMessageReactionDocument();
        doc.setId(UUID.randomUUID());
        doc.setRoomId(roomId);
        doc.setMessageId(msgId);
        doc.setAccountId(accountId);
        doc.setReactionType(reactionType);
        doc.setCreatedAt(Instant.now());
        doc.setUpdatedAt(Instant.now());
        return doc;
    }
}
