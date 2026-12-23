package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatMessageResponse;
import com.go.go.chat.dto.ChatHideMessageResponse;
import com.go.go.chat.dto.ChatMessagePageResponse;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.enums.ChatSystemEventType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatMessageValidator;
import com.go.go.chat.repository.ChatMessageReactionRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepositoryImpl;
import com.go.go.chat.service.ChatLastActivityService;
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
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

class ChatHideMessageForMeTest {

    private ChatAccessPolicy chatAccessPolicy;
    private ChatMessageValidator chatMessageValidator;
    private ChatMessageRepository chatMessageRepository;
    private ChatMessageReactionRepository chatMessageReactionRepository;
    private ChatRoomSequenceRepository chatRoomSequenceRepository;
    private AccountQueryService accountQueryService;
    private ChatRealtimePublisher realtimePublisher;
    private ChatMetrics chatMetrics;
    private ChatMessageServiceImpl messageService;

    private final UUID roomId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID callerId = UUID.randomUUID();
    private final UUID peerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        chatAccessPolicy = mock(ChatAccessPolicy.class);
        chatMessageValidator = mock(ChatMessageValidator.class);
        chatMessageRepository = mock(ChatMessageRepository.class);
        chatMessageReactionRepository = mock(ChatMessageReactionRepository.class);
        chatRoomSequenceRepository = mock(ChatRoomSequenceRepository.class);
        accountQueryService = mock(AccountQueryService.class);
        realtimePublisher = mock(ChatRealtimePublisher.class);
        chatMetrics = mock(ChatMetrics.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<ChatRealtimePublisher> publisherProvider = mock(ObjectProvider.class);
        when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);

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
    }

    @Test
    void hideMessageForMe_allowsOwnOthersRevokedAndArchivedRoom_andPublishesOnlyToCaller() {
        ChatRoomDocument archivedGroup = groupRoom(ChatRoomStatus.ARCHIVED);
        ChatRoomMemberDocument member = activeMember(callerId, null);
        UUID peerMessageId = UUID.randomUUID();
        ChatMessageDocument peerMessage = messageDoc(peerMessageId, peerId, 5L, "Hello", null, null);
        UUID revokedMessageId = UUID.randomUUID();
        ChatMessageDocument revokedMessage =
                messageDoc(revokedMessageId, callerId, 6L, "Revoked", null, Instant.now());

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(archivedGroup, member, null));
        when(chatMessageRepository.findByIdAndRoomId(peerMessageId, roomId))
                .thenReturn(Optional.of(peerMessage));
        when(chatMessageRepository.findByIdAndRoomId(revokedMessageId, roomId))
                .thenReturn(Optional.of(revokedMessage));

        ChatHideMessageResponse firstResult = messageService.hideMessageForMe(roomId, peerMessageId, callerId);
        ChatHideMessageResponse repeatResult = messageService.hideMessageForMe(roomId, peerMessageId, callerId);
        ChatHideMessageResponse revokedResult = messageService.hideMessageForMe(roomId, revokedMessageId, callerId);

        assertThat(firstResult.roomId()).isEqualTo(roomId);
        assertThat(firstResult.messageId()).isEqualTo(peerMessageId);
        assertThat(repeatResult.messageId()).isEqualTo(peerMessageId);
        assertThat(revokedResult.messageId()).isEqualTo(revokedMessageId);

        verify(chatRoomSequenceRepository, times(2)).hideMessageForAccount(roomId, peerMessageId, callerId);
        verify(chatRoomSequenceRepository).hideMessageForAccount(roomId, revokedMessageId, callerId);
        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());

        ArgumentCaptor<ChatEventPayload> payloadCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher, times(3)).publishToUser(eq(callerId), payloadCaptor.capture());
        assertThat(payloadCaptor.getAllValues())
                .allSatisfy(event -> {
                    assertThat(event.eventType()).isEqualTo(ChatEventType.MESSAGE_HIDDEN_FOR_ME);
                    assertThat(event.roomId()).isEqualTo(roomId);
                    assertThat(event.projectId()).isEqualTo(projectId);
                });
    }

    @Test
    void hideMessageForMe_rejectsSystemMessageAndOutOfRangeVisibleFromSeq() {
        ChatRoomDocument activeGroup = groupRoom(ChatRoomStatus.ACTIVE);
        ChatRoomMemberDocument member = activeMember(callerId, 10L);
        UUID systemMessageId = UUID.randomUUID();
        ChatMessageDocument systemMessage = messageDoc(systemMessageId, peerId, 12L, "MEMBER_ADDED", null, null);
        systemMessage.setSystemEventType(ChatSystemEventType.MEMBER_ADDED);

        UUID olderMessageId = UUID.randomUUID();
        ChatMessageDocument olderMessage = messageDoc(olderMessageId, peerId, 8L, "Before join", null, null);

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(activeGroup, member, null));
        when(chatMessageRepository.findByIdAndRoomId(systemMessageId, roomId))
                .thenReturn(Optional.of(systemMessage));
        when(chatMessageRepository.findByIdAndRoomId(olderMessageId, roomId))
                .thenReturn(Optional.of(olderMessage));

        assertThatThrownBy(() -> messageService.hideMessageForMe(roomId, systemMessageId, callerId))
                .isInstanceOf(BusinessConflictException.class)
                .satisfies(ex -> assertThat(((BusinessConflictException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.VALIDATION_FAILED));

        assertThatThrownBy(() -> messageService.hideMessageForMe(roomId, olderMessageId, callerId))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(chatRoomSequenceRepository, never()).hideMessageForAccount(any(), any(), any());
    }

    @Test
    void getMessages_masksReplyPreviewWhenOriginalHiddenByCallerOnly() {
        ChatRoomDocument room = dmRoom();
        ChatRoomMemberDocument callerMember = activeMember(callerId, null);
        UUID hiddenOriginalId = UUID.randomUUID();
        UUID replyId = UUID.randomUUID();

        ChatMessageDocument hiddenOriginal =
                messageDoc(hiddenOriginalId, peerId, 1L, "Private content", null, null);
        hiddenOriginal.setHiddenByAccountIds(Set.of(callerId));
        ChatMessageDocument replyMessage =
                messageDoc(replyId, callerId, 2L, "Reply text", hiddenOriginalId, null);

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, callerMember, null));
        when(chatMessageValidator.validateAndResolvePageLimit(null, null, 20)).thenReturn(20);
        when(chatMessageRepository.findVisibleLatestByRoomId(roomId, callerId, PageRequest.of(0, 20)))
                .thenReturn(new SliceImpl<>(List.of(replyMessage)));
        when(chatMessageRepository.findByRoomIdAndIdIn(eq(roomId), any()))
                .thenReturn(List.of(hiddenOriginal));
        when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(
                        callerId, new AccountSummary(callerId, "Khang", "k@go.local", null, true),
                        peerId, new AccountSummary(peerId, "Vinh", "v@go.local", null, true)));

        ChatMessagePageResponse page = messageService.getMessages(roomId, callerId, null, null, 20);

        assertThat(page.items()).hasSize(1);
        ChatMessageResponse replyItem = page.items().getFirst();
        assertThat(replyItem.replyTo()).isNotNull();
        assertThat(replyItem.replyTo().messageId()).isEqualTo(hiddenOriginalId);
        assertThat(replyItem.replyTo().hiddenForMe()).isTrue();
        assertThat(replyItem.replyTo().contentPreview()).isNull();
    }

    @Test
    void resolveVisibleLastActivities_fallsBackToPreviousVisibleMessageOrNull() {
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        ChatRoomSequenceRepository sequenceRepository = new ChatRoomSequenceRepositoryImpl(mongoTemplate);
        ChatLastActivityService lastActivityService = new ChatLastActivityService(sequenceRepository);

        UUID hiddenLatestMsgId = UUID.randomUUID();
        UUID previousVisibleMsgId = UUID.randomUUID();
        UUID emptyRoomId = UUID.randomUUID();
        UUID emptyRoomLatestMsgId = UUID.randomUUID();

        ChatRoomDocument roomWithFallback = groupRoom(ChatRoomStatus.ACTIVE);
        roomWithFallback.setLastActivity(ChatLastActivityService.createLastActivity(
                hiddenLatestMsgId, "MESSAGE", peerId, null, "Newest hidden", false, Instant.now()));

        ChatRoomDocument roomWithAllHidden = new ChatRoomDocument();
        roomWithAllHidden.setId(emptyRoomId);
        roomWithAllHidden.setRoomType(ChatRoomType.DM);
        roomWithAllHidden.setLastActivity(ChatLastActivityService.createLastActivity(
                emptyRoomLatestMsgId, "MESSAGE", callerId, null, "Only hidden", false, Instant.now()));

        ChatMessageDocument hiddenMarkerA = new ChatMessageDocument();
        hiddenMarkerA.setId(hiddenLatestMsgId);
        ChatMessageDocument hiddenMarkerB = new ChatMessageDocument();
        hiddenMarkerB.setId(emptyRoomLatestMsgId);

        ChatMessageDocument fallbackMessage =
                messageDoc(previousVisibleMsgId, callerId, 4L, "Visible older message", null, null);

        when(mongoTemplate.find(any(Query.class), eq(ChatMessageDocument.class)))
                .thenReturn(List.of(hiddenMarkerA, hiddenMarkerB));
        when(mongoTemplate.findOne(any(Query.class), eq(ChatMessageDocument.class)))
                .thenReturn(fallbackMessage)
                .thenReturn(null);

        Map<UUID, ChatRoomDocument.LastActivity> resolved = lastActivityService.resolveVisibleLastActivities(
                List.of(roomWithFallback, roomWithAllHidden),
                Map.of(roomId, activeMember(callerId, null)),
                callerId);

        assertThat(resolved.get(roomId)).isNotNull();
        assertThat(resolved.get(roomId).getSourceId()).isEqualTo(previousVisibleMsgId);
        assertThat(resolved.get(roomId).getPreviewText()).isEqualTo("Visible older message");
        assertThat(resolved.containsKey(emptyRoomId)).isTrue();
        assertThat(resolved.get(emptyRoomId)).isNull();
    }

    private ChatRoomDocument dmRoom() {
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setRoomType(ChatRoomType.DM);
        room.setDirectKey(ChatRoomDocument.buildDirectKey(callerId, peerId));
        return room;
    }

    private ChatRoomDocument groupRoom(ChatRoomStatus status) {
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setProjectId(projectId);
        room.setRoomType(ChatRoomType.GROUP);
        room.setStatus(status);
        return room;
    }

    private ChatRoomMemberDocument activeMember(UUID accountId, Long visibleFromSeq) {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setId(UUID.randomUUID());
        member.setRoomId(roomId);
        member.setAccountId(accountId);
        member.setRoomRole(ChatRoomRole.MEMBER);
        member.setStatus(ChatMemberStatus.ACTIVE);
        member.setVisibleFromSeq(visibleFromSeq);
        return member;
    }

    private ChatMessageDocument messageDoc(
            UUID id,
            UUID senderId,
            long seq,
            String content,
            UUID replyToMessageId,
            Instant revokedAt) {
        ChatMessageDocument doc = new ChatMessageDocument();
        doc.setId(id);
        doc.setRoomId(roomId);
        doc.setSenderAccountId(senderId);
        doc.setSeq(seq);
        doc.setClientMessageId(UUID.randomUUID());
        doc.setContent(content);
        doc.setReplyToMessageId(replyToMessageId);
        doc.setRevokedAt(revokedAt);
        doc.setCreatedAt(Instant.now());
        return doc;
    }
}
