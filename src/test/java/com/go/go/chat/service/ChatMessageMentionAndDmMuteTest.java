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
import com.go.go.chat.contract.ChatNotificationRequestedEvent;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.dto.DirectMessageOpenRequest;
import com.go.go.chat.dto.DirectMessageRoomResponse;
import com.go.go.chat.dto.SendChatMessageRequest;
import com.go.go.chat.dto.UpdateChatMessageRequest;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatMessageValidatorImpl;
import com.go.go.chat.repository.ChatMessageReactionRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.service.ChatMessageService.SendMessageResult;
import com.go.go.chat.service.DirectMessageService.OpenDirectMessageResult;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.exception.FieldValidationException;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

@ExtendWith(MockitoExtension.class)
class ChatMessageMentionAndDmMuteTest {

    @Mock
    private ChatAccessPolicy chatAccessPolicy;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private ChatMessageReactionRepository chatMessageReactionRepository;

    @Mock
    private ChatRoomSequenceRepository chatRoomSequenceRepository;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Mock
    private ChatRoomRepository chatRoomRepository;

    @Mock
    private AccountQueryService accountQueryService;

    @Mock
    private ChatRealtimePublisher realtimePublisher;

    @Mock
    private ChatMetrics chatMetrics;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private MongoTemplate mongoTemplate;

    private ChatMessageServiceImpl chatMessageService;
    private DirectMessageServiceImpl directMessageService;
    private UUID callerAccountId;
    private UUID peerAccountId;
    private UUID mutedMemberAccountId;
    private UUID groupRoomId;
    private UUID dmRoomId;
    private UUID projectId;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<ChatRealtimePublisher> publisherProvider = org.mockito.Mockito.mock(ObjectProvider.class);
        lenient().when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);

        ObjectProvider<ChatRoomMemberRepository> memberRepoProvider = org.mockito.Mockito.mock(ObjectProvider.class);
        lenient().when(memberRepoProvider.getIfAvailable()).thenReturn(chatRoomMemberRepository);

        ObjectProvider<ApplicationEventPublisher> eventPublisherProvider =
                org.mockito.Mockito.mock(ObjectProvider.class);
        lenient().when(eventPublisherProvider.getIfAvailable()).thenReturn(applicationEventPublisher);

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
                memberRepoProvider,
                null,
                eventPublisherProvider);

        ChatLastActivityService lastActivityService = new ChatLastActivityService(chatRoomSequenceRepository);
        directMessageService = new DirectMessageServiceImpl(
                chatAccessPolicy,
                accountQueryService,
                chatRoomRepository,
                chatRoomMemberRepository,
                lastActivityService,
                mongoTemplate,
                chatMetrics);

        callerAccountId = UUID.randomUUID();
        peerAccountId = UUID.randomUUID();
        mutedMemberAccountId = UUID.randomUUID();
        groupRoomId = UUID.randomUUID();
        dmRoomId = UUID.randomUUID();
        projectId = UUID.randomUUID();

        lenient()
                .when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(
                        callerAccountId,
                        new AccountSummary(callerAccountId, "Khang", "khang@go.test", null, true),
                        peerAccountId,
                        new AccountSummary(peerAccountId, "Luan", "luan@go.test", null, true),
                        mutedMemberAccountId,
                        new AccountSummary(mutedMemberAccountId, "Gia", "gia@go.test", null, true)));
    }

    @Test
    void directMessageService_returnsCallerMutedStateInOpenAndList() {
        String directKey = ChatRoomDocument.buildDirectKey(callerAccountId, peerAccountId);
        ChatRoomDocument dmRoom = new ChatRoomDocument();
        dmRoom.setId(dmRoomId);
        dmRoom.setRoomType(ChatRoomType.DM);
        dmRoom.setDirectKey(directKey);
        dmRoom.setLastSeq(4L);
        dmRoom.setCreatedAt(Instant.now().minusSeconds(60));
        dmRoom.setUpdatedAt(Instant.now());

        ChatRoomMemberDocument callerMember = buildMember(dmRoomId, callerAccountId, true, 4L);
        ChatRoomMemberDocument peerMember = buildMember(dmRoomId, peerAccountId, false, 3L);

        when(accountQueryService.findEnabledAccount(peerAccountId))
                .thenReturn(Optional.of(new AccountSummary(peerAccountId, "Luan", "luan@go.test", null, true)));
        when(chatRoomRepository.findByDirectKey(directKey)).thenReturn(Optional.of(dmRoom));
        when(chatRoomMemberRepository.findByRoomIdAndAccountId(dmRoomId, callerAccountId))
                .thenReturn(Optional.of(callerMember));
        when(chatRoomMemberRepository.findByRoomIdAndAccountId(dmRoomId, peerAccountId))
                .thenReturn(Optional.of(peerMember));

        OpenDirectMessageResult openResult =
                directMessageService.openOrCreateDirectMessage(callerAccountId, new DirectMessageOpenRequest(peerAccountId));
        assertThat(openResult.room().muted()).isTrue();

        when(chatRoomMemberRepository.findByAccountIdAndStatusAndProjectId(
                        callerAccountId, ChatMemberStatus.ACTIVE, null))
                .thenReturn(List.of(callerMember));
        when(mongoTemplate.count(any(Query.class), eq(ChatRoomDocument.class))).thenReturn(1L);
        when(mongoTemplate.find(any(Query.class), eq(ChatRoomDocument.class))).thenReturn(List.of(dmRoom));
        when(mongoTemplate.find(any(Query.class), eq(ChatRoomMemberDocument.class)))
                .thenReturn(List.of(callerMember, peerMember));

        ChatRoomPageResponse<DirectMessageRoomResponse> listResult =
                directMessageService.listDirectMessages(callerAccountId, 0, 20);
        assertThat(listResult.items()).hasSize(1);
        assertThat(listResult.items().getFirst().muted()).isTrue();
    }

    @Test
    void sendMessage_inDmOrSelfChat_rejectsBothIndividualMentionAndMentionAll() {
        ChatRoomDocument dmRoom = new ChatRoomDocument();
        dmRoom.setId(dmRoomId);
        dmRoom.setRoomType(ChatRoomType.DM);
        dmRoom.setDirectKey(ChatRoomDocument.buildDirectKey(callerAccountId, peerAccountId));
        ChatRoomMemberDocument dmCaller = buildMember(dmRoomId, callerAccountId, false, 0L);

        when(chatAccessPolicy.requireCanSendMessage(dmRoomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(dmRoom, dmCaller, null));

        SendChatMessageRequest mentionUserRequest = new SendChatMessageRequest(
                UUID.randomUUID(), "Hello @Luan", null, null, List.of(peerAccountId), false);
        assertThatThrownBy(() -> chatMessageService.sendMessage(dmRoomId, callerAccountId, mentionUserRequest))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(ex -> assertThat(((FieldValidationException) ex).getDetails())
                        .containsKey("mentionedAccountIds"));

        SendChatMessageRequest mentionAllRequest = new SendChatMessageRequest(
                UUID.randomUUID(), "Hello @all", null, null, null, true);
        assertThatThrownBy(() -> chatMessageService.sendMessage(dmRoomId, callerAccountId, mentionAllRequest))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(ex -> assertThat(((FieldValidationException) ex).getDetails())
                        .containsKey("mentionAll"));

        ChatRoomDocument selfRoom = new ChatRoomDocument();
        selfRoom.setId(dmRoomId);
        selfRoom.setRoomType(ChatRoomType.DM);
        selfRoom.setDirectKey(ChatRoomDocument.buildDirectKey(callerAccountId, callerAccountId));
        when(chatAccessPolicy.requireCanSendMessage(dmRoomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(selfRoom, dmCaller, null));

        SendChatMessageRequest selfMentionRequest = new SendChatMessageRequest(
                UUID.randomUUID(), "Note @me", null, null, List.of(callerAccountId), false);
        assertThatThrownBy(() -> chatMessageService.sendMessage(dmRoomId, callerAccountId, selfMentionRequest))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(ex -> assertThat(((FieldValidationException) ex).getDetails())
                        .containsKey("mentionedAccountIds"));
    }

    @Test
    void sendMessage_inGroup_normalizesMentionsAndExcludesMutedAndSenderFromNotifications() {
        ChatRoomDocument groupRoom = buildGroupRoom();
        ChatRoomMemberDocument callerMember = buildMember(groupRoomId, callerAccountId, false, 0L);
        ChatRoomMemberDocument activePeer = buildMember(groupRoomId, peerAccountId, false, 0L);
        ChatRoomMemberDocument mutedMember = buildMember(groupRoomId, mutedMemberAccountId, true, 0L);

        when(chatAccessPolicy.requireCanSendMessage(groupRoomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMember, null));
        when(chatRoomMemberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupRoomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(callerMember, activePeer, mutedMember));
        when(chatMessageRepository.findByRoomIdAndClientMessageId(any(), any())).thenReturn(Optional.empty());
        when(chatRoomSequenceRepository.nextSequence(groupRoomId)).thenReturn(7L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SendChatMessageRequest request = new SendChatMessageRequest(
                UUID.randomUUID(),
                "Check this @Luan @Gia",
                null,
                null,
                List.of(callerAccountId, peerAccountId, mutedMemberAccountId, peerAccountId),
                false);

        SendMessageResult result = chatMessageService.sendMessage(groupRoomId, callerAccountId, request);

        assertThat(result.created()).isTrue();
        assertThat(result.message().mentionedAccountIds()).containsExactly(peerAccountId, mutedMemberAccountId);
        assertThat(result.message().mentionAll()).isFalse();

        ArgumentCaptor<ChatNotificationRequestedEvent> eventCaptor =
                ArgumentCaptor.forClass(ChatNotificationRequestedEvent.class);
        verify(applicationEventPublisher).publishEvent(eventCaptor.capture());

        ChatNotificationRequestedEvent notificationEvent = eventCaptor.getValue();
        assertThat(notificationEvent.eventType()).isEqualTo("CHAT_MENTION");
        assertThat(notificationEvent.targetType()).isEqualTo("CHAT_MESSAGE");
        assertThat(notificationEvent.recipientAccountIds()).containsExactly(peerAccountId);
        assertThat(notificationEvent.occurredAt()).isEqualTo(result.message().createdAt());
    }

    @Test
    void sendMessage_inGroupWithMentionAll_notifiesAllActiveUnmutedExceptSender() {
        ChatRoomDocument groupRoom = buildGroupRoom();
        ChatRoomMemberDocument callerMember = buildMember(groupRoomId, callerAccountId, false, 0L);
        ChatRoomMemberDocument activePeer = buildMember(groupRoomId, peerAccountId, false, 0L);
        ChatRoomMemberDocument mutedMember = buildMember(groupRoomId, mutedMemberAccountId, true, 0L);

        when(chatAccessPolicy.requireCanSendMessage(groupRoomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMember, null));
        when(chatRoomMemberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupRoomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(callerMember, activePeer, mutedMember));
        when(chatMessageRepository.findByRoomIdAndClientMessageId(any(), any())).thenReturn(Optional.empty());
        when(chatRoomSequenceRepository.nextSequence(groupRoomId)).thenReturn(8L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SendChatMessageRequest request = new SendChatMessageRequest(
                UUID.randomUUID(), "@all Standup now", null, null, null, true);

        SendMessageResult result = chatMessageService.sendMessage(groupRoomId, callerAccountId, request);

        assertThat(result.message().mentionAll()).isTrue();
        ArgumentCaptor<ChatNotificationRequestedEvent> eventCaptor =
                ArgumentCaptor.forClass(ChatNotificationRequestedEvent.class);
        verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue().recipientAccountIds()).containsExactly(peerAccountId);
    }

    @Test
    void sendMessage_inGroupWithNonMemberMention_throwsFieldValidationException() {
        ChatRoomDocument groupRoom = buildGroupRoom();
        ChatRoomMemberDocument callerMember = buildMember(groupRoomId, callerAccountId, false, 0L);
        UUID outsiderId = UUID.randomUUID();

        when(chatAccessPolicy.requireCanSendMessage(groupRoomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMember, null));
        when(chatRoomMemberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupRoomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(callerMember));

        SendChatMessageRequest request = new SendChatMessageRequest(
                UUID.randomUUID(), "Hey @outsider", null, null, List.of(outsiderId), false);

        assertThatThrownBy(() -> chatMessageService.sendMessage(groupRoomId, callerAccountId, request))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(ex -> assertThat(((FieldValidationException) ex).getDetails())
                        .containsKey("mentionedAccountIds"));
        verify(applicationEventPublisher, never()).publishEvent(any());
    }

    @Test
    void updateMessage_notifiesOnlyNewlyAddedUnmutedMentionsWithEditedAt() {
        ChatRoomDocument groupRoom = buildGroupRoom();
        ChatRoomMemberDocument callerMember = buildMember(groupRoomId, callerAccountId, false, 0L);
        ChatRoomMemberDocument activePeer = buildMember(groupRoomId, peerAccountId, false, 0L);
        ChatRoomMemberDocument thirdUnmutedMember = buildMember(groupRoomId, mutedMemberAccountId, false, 0L);

        UUID messageId = UUID.randomUUID();
        ChatMessageDocument existingMessage = new ChatMessageDocument();
        existingMessage.setId(messageId);
        existingMessage.setRoomId(groupRoomId);
        existingMessage.setProjectId(projectId);
        existingMessage.setSenderAccountId(callerAccountId);
        existingMessage.setSeq(10L);
        existingMessage.setClientMessageId(UUID.randomUUID());
        existingMessage.setContent("Initial text");
        existingMessage.setAttachmentIds(List.of(UUID.randomUUID()));
        existingMessage.setMentionedAccountIds(List.of(peerAccountId));
        existingMessage.setMentionAll(false);
        existingMessage.setCreatedAt(Instant.now().minusSeconds(120));

        when(chatMessageRepository.findByIdAndRoomId(messageId, groupRoomId)).thenReturn(Optional.of(existingMessage));
        when(chatAccessPolicy.requireCanEditMessage(groupRoomId, existingMessage, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMember, null));
        when(chatRoomMemberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupRoomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(callerMember, activePeer, thirdUnmutedMember));
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(chatMessageReactionRepository.findByRoomIdAndMessageId(groupRoomId, messageId)).thenReturn(List.of());

        UpdateChatMessageRequest updateRequest = new UpdateChatMessageRequest(
                "", List.of(peerAccountId, mutedMemberAccountId), false);
        ChatMessageResponse response =
                chatMessageService.updateMessage(groupRoomId, messageId, callerAccountId, updateRequest);

        assertThat(response.content()).isNull();
        assertThat(response.mentionedAccountIds()).containsExactly(peerAccountId, mutedMemberAccountId);

        ArgumentCaptor<ChatNotificationRequestedEvent> eventCaptor =
                ArgumentCaptor.forClass(ChatNotificationRequestedEvent.class);
        verify(applicationEventPublisher).publishEvent(eventCaptor.capture());

        ChatNotificationRequestedEvent notificationEvent = eventCaptor.getValue();
        assertThat(notificationEvent.recipientAccountIds()).containsExactly(mutedMemberAccountId);
        assertThat(notificationEvent.occurredAt()).isEqualTo(response.editedAt());
    }

    private ChatRoomDocument buildGroupRoom() {
        ChatRoomDocument groupRoom = new ChatRoomDocument();
        groupRoom.setId(groupRoomId);
        groupRoom.setProjectId(projectId);
        groupRoom.setRoomType(ChatRoomType.GROUP);
        groupRoom.setName("Backend Team");
        return groupRoom;
    }

    private ChatRoomMemberDocument buildMember(
            UUID roomId, UUID accountId, boolean muted, long lastReadSeq) {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setId(UUID.randomUUID());
        member.setRoomId(roomId);
        member.setAccountId(accountId);
        member.setRoomRole(ChatRoomRole.MEMBER);
        member.setStatus(ChatMemberStatus.ACTIVE);
        member.setVisibleFromSeq(0L);
        member.setLastReadSeq(lastReadSeq);
        member.setMuted(muted);
        return member;
    }
}
