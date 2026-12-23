package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatMessageSentEvent;
import com.go.go.chat.contract.ChatNotificationRequestedEvent;
import com.go.go.chat.dto.SendChatMessageRequest;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.messaging.ChatMessageEventPublisher;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatMessageValidatorImpl;
import com.go.go.chat.repository.ChatMessageReactionRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.service.ChatMessageService.SendMessageResult;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.messaging.EventPublishException;
import com.go.go.common.messaging.EventPublisher;
import com.go.go.common.messaging.RabbitMessagingProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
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
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class ChatMessageRabbitPublishTest {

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
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private EventPublisher eventPublisher;

    private ChatMessageEventPublisher spyMessageEventPublisher;
    private RabbitMessagingProperties rabbitMessagingProperties;
    private ChatMessageServiceImpl chatMessageService;
    private UUID roomId;
    private UUID senderAccountId;
    private ChatRoomDocument directRoom;
    private ChatRoomMemberDocument senderMember;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ChatMetrics chatMetrics = new ChatMetrics(new SimpleMeterRegistry());
        spyMessageEventPublisher = org.mockito.Mockito.spy(new ChatMessageEventPublisher(eventPublisher, chatMetrics));
        rabbitMessagingProperties = new RabbitMessagingProperties();
        rabbitMessagingProperties.setEnabled(false);

        ObjectProvider<ChatRealtimePublisher> realtimeProvider = org.mockito.Mockito.mock(ObjectProvider.class);
        lenient().when(realtimeProvider.getIfAvailable()).thenReturn(chatRealtimePublisher);

        ObjectProvider<ChatRoomMemberRepository> memberRepositoryProvider =
                org.mockito.Mockito.mock(ObjectProvider.class);
        lenient().when(memberRepositoryProvider.getIfAvailable()).thenReturn(chatRoomMemberRepository);

        ObjectProvider<ApplicationEventPublisher> applicationEventProvider =
                org.mockito.Mockito.mock(ObjectProvider.class);
        lenient().when(applicationEventProvider.getIfAvailable()).thenReturn(applicationEventPublisher);

        ObjectProvider<ChatMessageEventPublisher> messageEventPublisherProvider =
                org.mockito.Mockito.mock(ObjectProvider.class);
        lenient().when(messageEventPublisherProvider.getIfAvailable()).thenReturn(spyMessageEventPublisher);

        ObjectProvider<RabbitMessagingProperties> rabbitMessagingPropertiesProvider =
                org.mockito.Mockito.mock(ObjectProvider.class);
        lenient().when(rabbitMessagingPropertiesProvider.getIfAvailable()).thenReturn(rabbitMessagingProperties);

        chatMessageService = new ChatMessageServiceImpl(
                chatAccessPolicy,
                new ChatMessageValidatorImpl(),
                chatMessageRepository,
                chatMessageReactionRepository,
                chatRoomSequenceRepository,
                new ChatLastActivityService(chatRoomSequenceRepository),
                accountQueryService,
                realtimeProvider,
                chatMetrics,
                null,
                memberRepositoryProvider,
                null,
                applicationEventProvider,
                messageEventPublisherProvider,
                rabbitMessagingPropertiesProvider);

        roomId = UUID.randomUUID();
        senderAccountId = UUID.randomUUID();
        UUID peerAccountId = UUID.randomUUID();

        directRoom = new ChatRoomDocument();
        directRoom.setId(roomId);
        directRoom.setRoomType(ChatRoomType.DM);
        directRoom.setDirectKey(ChatRoomDocument.buildDirectKey(senderAccountId, peerAccountId));

        senderMember = new ChatRoomMemberDocument();
        senderMember.setRoomId(roomId);
        senderMember.setAccountId(senderAccountId);
        senderMember.setRoomRole(ChatRoomRole.MEMBER);
        senderMember.setStatus(ChatMemberStatus.ACTIVE);

        lenient()
                .when(chatAccessPolicy.requireCanSendMessage(roomId, senderAccountId))
                .thenReturn(new AuthorizedRoomContext(directRoom, senderMember, null));
        lenient()
                .when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(
                        senderAccountId,
                        new AccountSummary(senderAccountId, "Khang", "khang@go.test", null, true)));
    }

    @Test
    void sendMessage_newMessage_publishesMessageCreatedToRabbit() {
        UUID clientMessageId = UUID.randomUUID();
        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, clientMessageId))
                .thenReturn(Optional.empty());
        when(chatRoomSequenceRepository.nextSequence(roomId)).thenReturn(15L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SendMessageResult sendResult = chatMessageService.sendMessage(
                roomId, senderAccountId, new SendChatMessageRequest(clientMessageId, "Hello RabbitMQ", null, null, null, false, null));

        assertThat(sendResult.created()).isTrue();
        assertThat(sendResult.message().seq()).isEqualTo(15L);

        ArgumentCaptor<ChatMessageDocument> savedMessageCaptor = ArgumentCaptor.forClass(ChatMessageDocument.class);
        verify(spyMessageEventPublisher).publishMessageCreated(org.mockito.Mockito.eq(directRoom), savedMessageCaptor.capture());
        assertThat(savedMessageCaptor.getValue().getClientMessageId()).isEqualTo(clientMessageId);
        verify(eventPublisher).publish(any(), any(), any(), any());
    }

    @Test
    void sendMessage_duplicateClientMessageId_doesNotRepublishToRabbit() {
        UUID clientMessageId = UUID.randomUUID();
        ChatMessageDocument existingMessage = new ChatMessageDocument();
        existingMessage.setId(UUID.randomUUID());
        existingMessage.setRoomId(roomId);
        existingMessage.setSenderAccountId(senderAccountId);
        existingMessage.setSeq(15L);
        existingMessage.setClientMessageId(clientMessageId);
        existingMessage.setContent("Already saved");
        existingMessage.setAttachmentIds(List.of());
        existingMessage.setCreatedAt(Instant.now());

        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, clientMessageId))
                .thenReturn(Optional.of(existingMessage));

        SendMessageResult sendResult = chatMessageService.sendMessage(
                roomId, senderAccountId, new SendChatMessageRequest(clientMessageId, "Already saved", null, null, null, false, null));

        assertThat(sendResult.created()).isFalse();
        verifyNoInteractions(spyMessageEventPublisher);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void sendMessage_whenRabbitPublishFails_stillReturnsCreatedMessage() {
        UUID clientMessageId = UUID.randomUUID();
        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, clientMessageId))
                .thenReturn(Optional.empty());
        when(chatRoomSequenceRepository.nextSequence(roomId)).thenReturn(16L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(eventPublisher.publish(any(), any(), any(), any()))
                .thenThrow(new EventPublishException("Broker down"));

        SendMessageResult sendResult = chatMessageService.sendMessage(
                roomId, senderAccountId, new SendChatMessageRequest(clientMessageId, "Still saved", null, null, null, false, null));

        assertThat(sendResult.created()).isTrue();
        assertThat(sendResult.message().seq()).isEqualTo(16L);
        verify(spyMessageEventPublisher).publishMessageCreated(any(), any());
    }

    @Test
    void sendMessage_groupMentionWithRabbitEnabled_skipsSyncMentionNotificationAndPublishesToRabbit() {
        rabbitMessagingProperties.setEnabled(true);
        UUID groupRoomId = UUID.randomUUID();
        UUID mentionedAccountId = UUID.randomUUID();
        UUID clientMessageId = UUID.randomUUID();

        ChatRoomDocument groupRoom = new ChatRoomDocument();
        groupRoom.setId(groupRoomId);
        groupRoom.setRoomType(ChatRoomType.GROUP);
        groupRoom.setName("Phase 2 Group");

        ChatRoomMemberDocument groupSender = new ChatRoomMemberDocument();
        groupSender.setRoomId(groupRoomId);
        groupSender.setAccountId(senderAccountId);
        groupSender.setRoomRole(ChatRoomRole.MEMBER);
        groupSender.setStatus(ChatMemberStatus.ACTIVE);

        ChatRoomMemberDocument groupMentioned = new ChatRoomMemberDocument();
        groupMentioned.setRoomId(groupRoomId);
        groupMentioned.setAccountId(mentionedAccountId);
        groupMentioned.setRoomRole(ChatRoomRole.MEMBER);
        groupMentioned.setStatus(ChatMemberStatus.ACTIVE);
        groupMentioned.setMuted(false);

        when(chatAccessPolicy.requireCanSendMessage(groupRoomId, senderAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, groupSender, null));
        when(chatRoomMemberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupRoomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(groupSender, groupMentioned));
        when(chatMessageRepository.findByRoomIdAndClientMessageId(groupRoomId, clientMessageId))
                .thenReturn(Optional.empty());
        when(chatRoomSequenceRepository.nextSequence(groupRoomId)).thenReturn(21L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> {
                    ChatMessageDocument doc = invocation.getArgument(0);
                    if (doc.getId() == null) {
                        doc.setId(UUID.randomUUID());
                    }
                    if (doc.getCreatedAt() == null) {
                        doc.setCreatedAt(Instant.now());
                    }
                    return doc;
                });

        SendMessageResult sendResult = chatMessageService.sendMessage(
                groupRoomId,
                senderAccountId,
                new SendChatMessageRequest(
                        clientMessageId, "Ping @member", null, null, List.of(mentionedAccountId), false, null));

        assertThat(sendResult.created()).isTrue();
        verify(spyMessageEventPublisher).publishMessageCreated(org.mockito.Mockito.eq(groupRoom), any());
        verify(applicationEventPublisher).publishEvent(any(ChatMessageSentEvent.class));
        org.mockito.Mockito.verify(applicationEventPublisher, org.mockito.Mockito.never())
                .publishEvent(any(ChatNotificationRequestedEvent.class));
    }

    @Test
    void sendMessage_groupMentionWithRabbitDisabled_publishesSyncMentionNotification() {
        rabbitMessagingProperties.setEnabled(false);
        UUID groupRoomId = UUID.randomUUID();
        UUID mentionedAccountId = UUID.randomUUID();
        UUID clientMessageId = UUID.randomUUID();

        ChatRoomDocument groupRoom = new ChatRoomDocument();
        groupRoom.setId(groupRoomId);
        groupRoom.setRoomType(ChatRoomType.GROUP);
        groupRoom.setName("Phase 2 Group");

        ChatRoomMemberDocument groupSender = new ChatRoomMemberDocument();
        groupSender.setRoomId(groupRoomId);
        groupSender.setAccountId(senderAccountId);
        groupSender.setRoomRole(ChatRoomRole.MEMBER);
        groupSender.setStatus(ChatMemberStatus.ACTIVE);

        ChatRoomMemberDocument groupMentioned = new ChatRoomMemberDocument();
        groupMentioned.setRoomId(groupRoomId);
        groupMentioned.setAccountId(mentionedAccountId);
        groupMentioned.setRoomRole(ChatRoomRole.MEMBER);
        groupMentioned.setStatus(ChatMemberStatus.ACTIVE);
        groupMentioned.setMuted(false);

        when(chatAccessPolicy.requireCanSendMessage(groupRoomId, senderAccountId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, groupSender, null));
        when(chatRoomMemberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupRoomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(groupSender, groupMentioned));
        when(chatMessageRepository.findByRoomIdAndClientMessageId(groupRoomId, clientMessageId))
                .thenReturn(Optional.empty());
        when(chatRoomSequenceRepository.nextSequence(groupRoomId)).thenReturn(22L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(invocation -> {
                    ChatMessageDocument doc = invocation.getArgument(0);
                    if (doc.getId() == null) {
                        doc.setId(UUID.randomUUID());
                    }
                    if (doc.getCreatedAt() == null) {
                        doc.setCreatedAt(Instant.now());
                    }
                    return doc;
                });

        SendMessageResult sendResult = chatMessageService.sendMessage(
                groupRoomId,
                senderAccountId,
                new SendChatMessageRequest(
                        clientMessageId, "Ping @member sync", null, null, List.of(mentionedAccountId), false, null));

        assertThat(sendResult.created()).isTrue();
        verify(applicationEventPublisher).publishEvent(any(ChatMessageSentEvent.class));
        verify(applicationEventPublisher).publishEvent(any(ChatNotificationRequestedEvent.class));
    }
}
