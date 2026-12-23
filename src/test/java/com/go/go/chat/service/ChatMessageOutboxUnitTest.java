package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.config.ChatOutboxConfig.ChatMongoTransactionRunner;
import com.go.go.chat.config.ChatOutboxProperties;
import com.go.go.chat.dto.SendChatMessageRequest;
import com.go.go.chat.dto.UpdateChatMessageRequest;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatOutboxEventDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.messaging.ChatMessageCreatedEventPayload;
import com.go.go.chat.messaging.ChatMessageEventPublisher;
import com.go.go.chat.messaging.ChatMessagingConventions;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatMessageValidatorImpl;
import com.go.go.chat.repository.ChatMessageReactionRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatOutboxEventRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.service.ChatMessageService.SendMessageResult;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.messaging.EventEnvelope;
import com.go.go.common.messaging.RabbitMessagingProperties;
import com.go.go.common.messaging.SensitivePayloadGuard;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class ChatMessageOutboxUnitTest {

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
    private ChatRealtimePublisher chatRealtimePublisher;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Mock
    private ChatAttachmentService chatAttachmentService;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private ChatMessageEventPublisher chatMessageEventPublisher;

    @Mock
    private ChatOutboxEventRepository chatOutboxEventRepository;

    private ChatOutboxProperties chatOutboxProperties;
    private ChatOutboxService spyOutboxService;
    private ChatMessageServiceImpl chatMessageService;
    private ObjectMapper objectMapper;

    private UUID roomId;
    private UUID projectId;
    private UUID callerAccountId;
    private UUID mentionedAccountId;
    private ChatRoomDocument groupRoom;
    private ChatRoomMemberDocument callerMembership;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        objectMapper = new ObjectMapper();
        chatOutboxProperties = new ChatOutboxProperties();
        chatOutboxProperties.setEnabled(true);
        chatOutboxProperties.setTransactionsEnabled(true);

        ChatMongoTransactionRunner transactionRunner = mock(ChatMongoTransactionRunner.class);
        lenient().when(transactionRunner.runInTransaction(any())).thenAnswer(invocation -> {
            Supplier<?> writeAction = invocation.getArgument(0);
            return writeAction.get();
        });

        ObjectProvider<ChatMongoTransactionRunner> transactionRunnerProvider = mock(ObjectProvider.class);
        lenient().when(transactionRunnerProvider.getIfAvailable()).thenReturn(transactionRunner);

        spyOutboxService = spy(new ChatOutboxService(
                chatOutboxEventRepository,
                new SensitivePayloadGuard(objectMapper),
                chatOutboxProperties,
                transactionRunnerProvider));

        lenient().when(chatOutboxEventRepository.save(any(ChatOutboxEventDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ObjectProvider<ChatRealtimePublisher> realtimePublisherProvider = mock(ObjectProvider.class);
        lenient().when(realtimePublisherProvider.getIfAvailable()).thenReturn(chatRealtimePublisher);

        ObjectProvider<ChatRoomMemberRepository> memberRepositoryProvider = mock(ObjectProvider.class);
        lenient().when(memberRepositoryProvider.getIfAvailable()).thenReturn(chatRoomMemberRepository);

        ObjectProvider<ChatAttachmentService> attachmentServiceProvider = mock(ObjectProvider.class);
        lenient().when(attachmentServiceProvider.getIfAvailable()).thenReturn(chatAttachmentService);

        ObjectProvider<ApplicationEventPublisher> applicationEventProvider = mock(ObjectProvider.class);
        lenient().when(applicationEventProvider.getIfAvailable()).thenReturn(applicationEventPublisher);

        ObjectProvider<ChatMessageEventPublisher> messageEventPublisherProvider = mock(ObjectProvider.class);
        lenient().when(messageEventPublisherProvider.getIfAvailable()).thenReturn(chatMessageEventPublisher);

        RabbitMessagingProperties rabbitMessagingProperties = new RabbitMessagingProperties();
        rabbitMessagingProperties.setEnabled(true);
        ObjectProvider<RabbitMessagingProperties> rabbitPropertiesProvider = mock(ObjectProvider.class);
        lenient().when(rabbitPropertiesProvider.getIfAvailable()).thenReturn(rabbitMessagingProperties);

        ObjectProvider<ChatOutboxService> outboxServiceProvider = mock(ObjectProvider.class);
        lenient().when(outboxServiceProvider.getIfAvailable()).thenReturn(spyOutboxService);

        chatMessageService = new ChatMessageServiceImpl(
                chatAccessPolicy,
                new ChatMessageValidatorImpl(),
                chatMessageRepository,
                chatMessageReactionRepository,
                chatRoomSequenceRepository,
                new ChatLastActivityService(chatRoomSequenceRepository),
                accountQueryService,
                realtimePublisherProvider,
                new ChatMetrics(new SimpleMeterRegistry()),
                null,
                memberRepositoryProvider,
                attachmentServiceProvider,
                applicationEventProvider,
                messageEventPublisherProvider,
                rabbitPropertiesProvider,
                outboxServiceProvider);

        roomId = UUID.randomUUID();
        projectId = UUID.randomUUID();
        callerAccountId = UUID.randomUUID();
        mentionedAccountId = UUID.randomUUID();

        groupRoom = new ChatRoomDocument();
        groupRoom.setId(roomId);
        groupRoom.setProjectId(projectId);
        groupRoom.setRoomType(ChatRoomType.GROUP);

        callerMembership = new ChatRoomMemberDocument();
        callerMembership.setRoomId(roomId);
        callerMembership.setAccountId(callerAccountId);
        callerMembership.setRoomRole(ChatRoomRole.MEMBER);
        callerMembership.setStatus(ChatMemberStatus.ACTIVE);
        callerMembership.setVisibleFromSeq(0L);

        ChatRoomMemberDocument mentionedMembership = new ChatRoomMemberDocument();
        mentionedMembership.setRoomId(roomId);
        mentionedMembership.setAccountId(mentionedAccountId);
        mentionedMembership.setRoomRole(ChatRoomRole.MEMBER);
        mentionedMembership.setStatus(ChatMemberStatus.ACTIVE);

        lenient().when(chatRoomMemberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(roomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(callerMembership, mentionedMembership));
        lenient().when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(
                        callerAccountId,
                        new AccountSummary(callerAccountId, "Khang", "khang@go.test", null, true)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendMessage_whenOutboxEnabled_executesAtomicallyEnqueuesCreatedEventAndSkipsDirectPublish() {
        UUID clientMessageId = UUID.randomUUID();
        when(chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMembership, null));
        when(chatRoomSequenceRepository.nextSequence(roomId)).thenReturn(15L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SendChatMessageRequest sendRequest = new SendChatMessageRequest(
                clientMessageId,
                "secret bearer token in message text must never reach outbox",
                null,
                null,
                List.of(mentionedAccountId),
                false,
                null);

        SendMessageResult sendResult = chatMessageService.sendMessage(roomId, callerAccountId, sendRequest);

        assertThat(sendResult.created()).isTrue();
        verify(spyOutboxService).executeAtomically(any());

        ArgumentCaptor<EventEnvelope<Map<String, Object>>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(spyOutboxService).enqueue(
                eq(ChatMessagingConventions.CHAT_EVENTS_EXCHANGE),
                eq(ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED),
                envelopeCaptor.capture(),
                isNull());

        EventEnvelope<Map<String, Object>> capturedEnvelope = envelopeCaptor.getValue();
        assertThat(capturedEnvelope.eventType()).isEqualTo(ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED);
        assertThat(capturedEnvelope.aggregateType()).isEqualTo("message");
        assertThat(capturedEnvelope.payload()).doesNotContainKey("content");

        ChatMessageCreatedEventPayload consumerPayload =
                objectMapper.convertValue(capturedEnvelope.payload(), ChatMessageCreatedEventPayload.class);
        assertThat(consumerPayload.messageId()).isEqualTo(sendResult.message().messageId());
        assertThat(consumerPayload.roomId()).isEqualTo(roomId);
        assertThat(consumerPayload.projectId()).isEqualTo(projectId);
        assertThat(consumerPayload.roomType()).isEqualTo("GROUP");
        assertThat(consumerPayload.senderAccountId()).isEqualTo(callerAccountId);
        assertThat(consumerPayload.seq()).isEqualTo(15L);
        assertThat(consumerPayload.clientMessageId()).isEqualTo(clientMessageId);
        assertThat(consumerPayload.mentionedAccountIds()).containsExactly(mentionedAccountId);
        assertThat(consumerPayload.createdAt()).isNotNull();

        verifyNoInteractions(chatMessageEventPublisher);
    }

    @Test
    void sendMessage_whenOutboxDisabled_skipsOutboxAndUsesDirectPublisher() {
        chatOutboxProperties.setEnabled(false);
        UUID clientMessageId = UUID.randomUUID();

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMembership, null));
        when(chatRoomSequenceRepository.nextSequence(roomId)).thenReturn(16L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SendChatMessageRequest sendRequest =
                new SendChatMessageRequest(clientMessageId, "hello direct publish", null, null, null, false, null);

        SendMessageResult sendResult = chatMessageService.sendMessage(roomId, callerAccountId, sendRequest);

        assertThat(sendResult.created()).isTrue();
        verify(spyOutboxService, never()).executeAtomically(any());
        verify(spyOutboxService, never()).enqueue(any(), any(), any(), any());
        verify(chatMessageEventPublisher).publishMessageCreated(eq(groupRoom), any(ChatMessageDocument.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void updateMessage_whenOutboxEnabled_executesAtomicallyAndEnqueuesEditedEvent() {
        UUID messageId = UUID.randomUUID();
        ChatMessageDocument existingMessage = new ChatMessageDocument();
        existingMessage.setId(messageId);
        existingMessage.setRoomId(roomId);
        existingMessage.setProjectId(projectId);
        existingMessage.setSenderAccountId(callerAccountId);
        existingMessage.setSeq(20L);
        existingMessage.setContent("old text");
        existingMessage.setCreatedAt(Instant.now().minusSeconds(60));

        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(existingMessage));
        when(chatAccessPolicy.requireCanEditMessage(roomId, existingMessage, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMembership, null));
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UpdateChatMessageRequest updateRequest =
                new UpdateChatMessageRequest("updated sensitive text", List.of(mentionedAccountId), true);

        chatMessageService.updateMessage(roomId, messageId, callerAccountId, updateRequest);

        verify(spyOutboxService).executeAtomically(any());

        ArgumentCaptor<EventEnvelope<Map<String, Object>>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(spyOutboxService).enqueue(
                eq(ChatMessagingConventions.CHAT_EVENTS_EXCHANGE),
                eq(ChatMessagingConventions.ROUTING_KEY_MESSAGE_EDITED),
                envelopeCaptor.capture(),
                isNull());

        EventEnvelope<Map<String, Object>> capturedEnvelope = envelopeCaptor.getValue();
        assertThat(capturedEnvelope.eventType()).isEqualTo(ChatMessagingConventions.ROUTING_KEY_MESSAGE_EDITED);
        assertThat(capturedEnvelope.payload()).doesNotContainKey("content");
        assertThat(capturedEnvelope.payload())
                .containsEntry("messageId", messageId.toString())
                .containsEntry("roomId", roomId.toString())
                .containsEntry("seq", 20L)
                .containsEntry("mentionAll", true)
                .containsKey("editedAt");
        assertThat(capturedEnvelope.payload().get("mentionedAccountIds"))
                .isEqualTo(List.of(mentionedAccountId.toString()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void revokeMessage_whenOutboxEnabled_executesAtomicallyAndEnqueuesRevokedEvent() {
        UUID messageId = UUID.randomUUID();
        ChatMessageDocument existingMessage = new ChatMessageDocument();
        existingMessage.setId(messageId);
        existingMessage.setRoomId(roomId);
        existingMessage.setProjectId(projectId);
        existingMessage.setSenderAccountId(callerAccountId);
        existingMessage.setSeq(21L);
        existingMessage.setContent("to be revoked");
        existingMessage.setPinnedAt(Instant.now().minusSeconds(30));
        existingMessage.setPinnedBy(callerAccountId);

        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(existingMessage));
        when(chatAccessPolicy.requireCanRevokeMessage(roomId, existingMessage, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, callerMembership, null));
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        chatMessageService.revokeMessage(roomId, messageId, callerAccountId);

        verify(spyOutboxService).executeAtomically(any());
        verify(chatAttachmentService).markDeletedByTarget(ChatAttachmentTargetType.MESSAGE, messageId);

        ArgumentCaptor<EventEnvelope<Map<String, Object>>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(spyOutboxService).enqueue(
                eq(ChatMessagingConventions.CHAT_EVENTS_EXCHANGE),
                eq(ChatMessagingConventions.ROUTING_KEY_MESSAGE_REVOKED),
                envelopeCaptor.capture(),
                isNull());

        EventEnvelope<Map<String, Object>> capturedEnvelope = envelopeCaptor.getValue();
        assertThat(capturedEnvelope.eventType()).isEqualTo(ChatMessagingConventions.ROUTING_KEY_MESSAGE_REVOKED);
        assertThat(capturedEnvelope.payload()).doesNotContainKey("content");
        assertThat(capturedEnvelope.payload())
                .containsEntry("messageId", messageId.toString())
                .containsEntry("roomId", roomId.toString())
                .containsEntry("seq", 21L)
                .containsEntry("revokedBy", callerAccountId.toString())
                .containsEntry("wasPinned", true)
                .containsKey("revokedAt");
    }
}
