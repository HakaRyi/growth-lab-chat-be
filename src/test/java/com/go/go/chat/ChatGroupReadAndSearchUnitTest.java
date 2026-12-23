package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatMessageResponse;
import com.go.go.chat.dto.ChatReadStateResponse;
import com.go.go.chat.dto.ChatReadStateUpdateRequest;
import com.go.go.chat.dto.ChatSharedLinkResponse;
import com.go.go.chat.entities.ChatMessageDocument;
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
import com.go.go.chat.service.ChatMessageService;
import com.go.go.chat.service.ChatMessageServiceImpl;
import com.go.go.chat.service.ChatReadStateService;
import com.go.go.chat.service.ChatReadStateServiceImpl;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.exception.FieldValidationException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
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
class ChatGroupReadAndSearchUnitTest {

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

    private ChatReadStateService readStateService;
    private ChatMessageService messageService;

    private UUID roomId;
    private UUID projectId;
    private UUID callerId;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<ChatRealtimePublisher> publisherProvider = mock(ObjectProvider.class);
        lenient().when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);

        readStateService = new ChatReadStateServiceImpl(
                chatAccessPolicy, chatRoomSequenceRepository, publisherProvider, chatMetrics);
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
        projectId = UUID.randomUUID();
        callerId = UUID.randomUUID();
    }

    @Test
    void updateReadState_publishesReadStateUpdatedForProjectAndGlobalGroups() {
        ChatRoomDocument projectGroup = groupRoom(projectId, 12L);
        ChatRoomMemberDocument before = member(callerId, 5L, 0L);
        ChatRoomMemberDocument after = member(callerId, 11L, 0L);

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(projectGroup, before, null));
        when(chatRoomSequenceRepository.advanceMemberLastReadSeq(roomId, callerId, 11L))
                .thenReturn(Optional.of(after));

        ChatReadStateResponse res = readStateService.updateReadState(
                roomId, callerId, new ChatReadStateUpdateRequest(11L));

        assertThat(res.lastReadSeq()).isEqualTo(11L);
        ArgumentCaptor<ChatEventPayload> payloadCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToRoom(eq(roomId), eq(projectId), payloadCaptor.capture());
        assertThat(payloadCaptor.getValue().eventType()).isEqualTo(ChatEventType.READ_STATE_UPDATED);
        assertThat(payloadCaptor.getValue().projectId()).isEqualTo(projectId);

        ChatRoomDocument globalGroup = groupRoom(null, 6L);
        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(globalGroup, before, null));
        when(chatRoomSequenceRepository.advanceMemberLastReadSeq(roomId, callerId, 6L))
                .thenReturn(Optional.of(member(callerId, 6L, 0L)));

        readStateService.updateReadState(roomId, callerId, new ChatReadStateUpdateRequest(6L));
        verify(realtimePublisher).publishToRoom(eq(roomId), eq(null), any(ChatEventPayload.class));
    }

    @Test
    void searchMessages_quotesRegexAndRespectsVisibleFromSeq() {
        ChatRoomDocument group = groupRoom(projectId, 20L);
        ChatRoomMemberDocument m = member(callerId, 10L, 4L);
        ChatMessageDocument doc = messageDoc(15L, "Upgrade C++ (v2) completed");

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(group, m, null));
        when(chatMessageRepository.searchActiveVisibleMessages(
                roomId, 4L, Pattern.quote("C++ (v2)"), callerId, PageRequest.of(0, 15)))
                .thenReturn(new SliceImpl<>(List.of(doc)));
        when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(callerId, new AccountSummary(callerId, "Luan", "luan@go.local", null, true)));

        List<ChatMessageResponse> results = messageService.searchMessages(roomId, callerId, "  C++ (v2)  ", 15);
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().content()).contains("C++ (v2)");

        assertThatThrownBy(() -> messageService.searchMessages(roomId, callerId, "   ", 10))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    void searchMessages_withSenderAndDateFilters_delegatesToFilteredQueryAndValidatesDateOrder() {
        ChatRoomDocument group = groupRoom(projectId, 20L);
        ChatRoomMemberDocument m = member(callerId, 10L, 4L);
        UUID targetSenderId = UUID.randomUUID();
        Instant from = Instant.parse("2026-12-01T00:00:00Z");
        Instant to = Instant.parse("2026-12-10T23:59:59Z");
        ChatMessageDocument doc = messageDoc(16L, "Sprint 5 demo notes");
        doc.setSenderAccountId(targetSenderId);

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(group, m, null));
        when(chatRoomSequenceRepository.searchFilteredVisibleMessages(
                roomId, 4L, null, targetSenderId, from, to, callerId, 20))
                .thenReturn(List.of(doc));
        when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(
                        targetSenderId, new AccountSummary(targetSenderId, "Khang", "khang@go.local", null, true)));

        List<ChatMessageResponse> results =
                messageService.searchMessages(roomId, callerId, null, targetSenderId, from, to, null);
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().senderAccountId()).isEqualTo(targetSenderId);
        assertThat(results.getFirst().content()).isEqualTo("Sprint 5 demo notes");

        assertThatThrownBy(() -> messageService.searchMessages(
                        roomId, callerId, "notes", targetSenderId, to, from, 20))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    void listSharedLinks_extractsCleanUrlsAndDomains() {
        ChatRoomDocument group = groupRoom(projectId, 20L);
        ChatRoomMemberDocument m = member(callerId, 20L, 0L);
        ChatMessageDocument doc = messageDoc(
                18L, "Xem repo tai https://github.com/J4FMentorship/growth-lab-fe, hoac docs https://nextjs.org/docs.");

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(group, m, null));
        when(chatMessageRepository.searchActiveVisibleMessages(
                eq(roomId), eq(0L), any(String.class), eq(callerId), eq(PageRequest.of(0, 50))))
                .thenReturn(new SliceImpl<>(List.of(doc)));
        when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(callerId, new AccountSummary(callerId, "Luan", "luan@go.local", null, true)));

        List<ChatSharedLinkResponse> links = messageService.listSharedLinks(roomId, callerId, null);
        assertThat(links).hasSize(2);
        assertThat(links.get(0).url()).isEqualTo("https://github.com/J4FMentorship/growth-lab-fe");
        assertThat(links.get(0).domain()).isEqualTo("github.com");
        assertThat(links.get(1).url()).isEqualTo("https://nextjs.org/docs");
        assertThat(links.get(1).domain()).isEqualTo("nextjs.org");
    }

    private ChatRoomDocument groupRoom(UUID projId, long lastSeq) {
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setRoomType(ChatRoomType.GROUP);
        room.setProjectId(projId);
        room.setLastSeq(lastSeq);
        return room;
    }

    private ChatRoomMemberDocument member(UUID accountId, long lastReadSeq, long visibleFromSeq) {
        ChatRoomMemberDocument m = new ChatRoomMemberDocument();
        m.setId(UUID.randomUUID());
        m.setRoomId(roomId);
        m.setAccountId(accountId);
        m.setRoomRole(ChatRoomRole.MEMBER);
        m.setStatus(ChatMemberStatus.ACTIVE);
        m.setLastReadSeq(lastReadSeq);
        m.setVisibleFromSeq(visibleFromSeq);
        return m;
    }

    private ChatMessageDocument messageDoc(long seq, String content) {
        ChatMessageDocument doc = new ChatMessageDocument();
        doc.setId(UUID.randomUUID());
        doc.setRoomId(roomId);
        doc.setProjectId(projectId);
        doc.setSenderAccountId(callerId);
        doc.setSeq(seq);
        doc.setClientMessageId(UUID.randomUUID());
        doc.setContent(content);
        doc.setRevokedAt(null);
        doc.setCreatedAt(Instant.now());
        return doc;
    }
}
