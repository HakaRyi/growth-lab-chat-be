package com.go.go.chat.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.go.go.chat.contract.ChatNotificationRequestedEvent;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.common.messaging.EventEnvelope;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class ChatMessageNotificationRabbitConsumerTest {

    @Mock
    private ChatRoomRepository chatRoomRepository;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private ChatMessageNotificationRabbitConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new ChatMessageNotificationRabbitConsumer(
                chatRoomRepository,
                chatMessageRepository,
                chatRoomMemberRepository,
                applicationEventPublisher);
    }

    @Test
    void onMessageCreated_groupMention_filtersSenderAndMutedMembersAndPublishesNotification() {
        UUID roomId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        UUID activeUnmutedId = UUID.randomUUID();
        UUID activeMutedId = UUID.randomUUID();
        UUID nonMemberId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-14T10:15:30Z");

        ChatRoomDocument room = buildGroupRoom(roomId, projectId, "Backend Group");
        ChatMessageDocument savedMessage = buildMessage(messageId, roomId, senderId, "  @active check this PR  ", createdAt);

        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(room));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(savedMessage));
        when(chatRoomMemberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(roomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(
                        buildMember(roomId, senderId, false),
                        buildMember(roomId, activeUnmutedId, false),
                        buildMember(roomId, activeMutedId, true)));

        ChatMessageCreatedEventPayload payload = new ChatMessageCreatedEventPayload(
                messageId,
                roomId,
                projectId,
                "GROUP",
                senderId,
                12L,
                UUID.randomUUID(),
                List.of(),
                false,
                false,
                List.of(senderId, activeUnmutedId, activeMutedId, nonMemberId),
                null,
                createdAt);

        consumer.onMessageCreated(EventEnvelope.of(
                ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED,
                "message",
                messageId.toString(),
                payload));

        ArgumentCaptor<ChatNotificationRequestedEvent> eventCaptor =
                ArgumentCaptor.forClass(ChatNotificationRequestedEvent.class);
        verify(applicationEventPublisher).publishEvent(eventCaptor.capture());

        ChatNotificationRequestedEvent event = eventCaptor.getValue();
        assertThat(event.eventType()).isEqualTo("CHAT_MENTION");
        assertThat(event.projectId()).isEqualTo(projectId);
        assertThat(event.actorAccountId()).isEqualTo(senderId);
        assertThat(event.targetType()).isEqualTo("CHAT_MESSAGE");
        assertThat(event.targetId()).isEqualTo(messageId);
        assertThat(event.roomId()).isEqualTo(roomId);
        assertThat(event.roomType()).isEqualTo("GROUP");
        assertThat(event.roomName()).isEqualTo("Backend Group");
        assertThat(event.previewText()).isEqualTo("@active check this PR");
        assertThat(event.recipientAccountIds()).containsExactly(activeUnmutedId);
        assertThat(event.occurredAt()).isEqualTo(createdAt);
    }

    @Test
    void onMessageCreated_mentionAllAttachmentOnly_notifiesAllUnmutedMembersWithAttachmentFallback() {
        UUID roomId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        UUID memberOneId = UUID.randomUUID();
        UUID memberTwoId = UUID.randomUUID();
        UUID mutedMemberId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-14T11:00:00Z");

        ChatRoomDocument room = buildGroupRoom(roomId, null, "Global Group");
        ChatMessageDocument savedMessage = buildMessage(messageId, roomId, senderId, null, createdAt);
        savedMessage.setAttachmentIds(List.of(UUID.randomUUID()));

        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(room));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(savedMessage));
        when(chatRoomMemberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(roomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(
                        buildMember(roomId, senderId, false),
                        buildMember(roomId, memberOneId, false),
                        buildMember(roomId, memberTwoId, false),
                        buildMember(roomId, mutedMemberId, true)));

        ChatMessageCreatedEventPayload payload = new ChatMessageCreatedEventPayload(
                messageId,
                roomId,
                null,
                "GROUP",
                senderId,
                25L,
                UUID.randomUUID(),
                savedMessage.getAttachmentIds(),
                false,
                true,
                List.of(),
                null,
                createdAt);

        consumer.onMessageCreated(EventEnvelope.of(
                ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED,
                "message",
                messageId.toString(),
                payload));

        ArgumentCaptor<ChatNotificationRequestedEvent> eventCaptor =
                ArgumentCaptor.forClass(ChatNotificationRequestedEvent.class);
        verify(applicationEventPublisher).publishEvent(eventCaptor.capture());

        ChatNotificationRequestedEvent event = eventCaptor.getValue();
        assertThat(event.projectId()).isNull();
        assertThat(event.roomType()).isEqualTo("GROUP");
        assertThat(event.previewText()).isEqualTo("[Tệp đính kèm]");
        assertThat(event.recipientAccountIds()).containsExactlyInAnyOrder(memberOneId, memberTwoId);
    }

    @Test
    void onMessageCreated_nonGroupOrNoMentions_skipsWithoutQueryingRepositories() {
        UUID roomId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();

        ChatMessageCreatedEventPayload dmPayload = new ChatMessageCreatedEventPayload(
                messageId,
                roomId,
                null,
                "DM",
                senderId,
                1L,
                UUID.randomUUID(),
                List.of(),
                false,
                false,
                List.of(UUID.randomUUID()),
                null,
                Instant.now());

        consumer.onMessageCreated(EventEnvelope.of(
                ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED,
                "message",
                messageId.toString(),
                dmPayload));

        ChatMessageCreatedEventPayload noMentionGroupPayload = new ChatMessageCreatedEventPayload(
                messageId,
                roomId,
                null,
                "GROUP",
                senderId,
                2L,
                UUID.randomUUID(),
                List.of(),
                false,
                false,
                List.of(),
                null,
                Instant.now());

        consumer.onMessageCreated(EventEnvelope.of(
                ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED,
                "message",
                messageId.toString(),
                noMentionGroupPayload));

        verifyNoInteractions(chatRoomRepository, chatMessageRepository, chatRoomMemberRepository, applicationEventPublisher);
    }

    @Test
    void onMessageCreated_revokedMessage_skipsPublishingNotification() {
        UUID roomId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();

        ChatRoomDocument room = buildGroupRoom(roomId, null, "Backend Group");
        ChatMessageDocument revokedMessage = buildMessage(messageId, roomId, senderId, "@user hi", Instant.now());
        revokedMessage.setRevokedAt(Instant.now());

        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(room));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId)).thenReturn(Optional.of(revokedMessage));

        ChatMessageCreatedEventPayload payload = new ChatMessageCreatedEventPayload(
                messageId,
                roomId,
                null,
                "GROUP",
                senderId,
                8L,
                UUID.randomUUID(),
                List.of(),
                false,
                false,
                List.of(targetId),
                null,
                Instant.now());

        consumer.onMessageCreated(EventEnvelope.of(
                ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED,
                "message",
                messageId.toString(),
                payload));

        verifyNoInteractions(chatRoomMemberRepository, applicationEventPublisher);
    }

    @Test
    @SuppressWarnings("unchecked")
    void onMessageCreated_malformedEnvelopeOrMissingIdentifiers_throwsAmqpRejectAndDontRequeue() {
        assertThatThrownBy(() -> consumer.onMessageCreated(null))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);

        EventEnvelope<ChatMessageCreatedEventPayload> nullPayloadEnvelope = mock(EventEnvelope.class);
        when(nullPayloadEnvelope.payload()).thenReturn(null);
        assertThatThrownBy(() -> consumer.onMessageCreated(nullPayloadEnvelope))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);

        ChatMessageCreatedEventPayload missingRoomIdPayload = new ChatMessageCreatedEventPayload(
                UUID.randomUUID(),
                null,
                null,
                "GROUP",
                UUID.randomUUID(),
                1L,
                UUID.randomUUID(),
                List.of(),
                false,
                true,
                List.of(),
                null,
                Instant.now());
        EventEnvelope<ChatMessageCreatedEventPayload> incompleteEnvelope = EventEnvelope.of(
                ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED,
                "message",
                "msg-1",
                missingRoomIdPayload);

        assertThatThrownBy(() -> consumer.onMessageCreated(incompleteEnvelope))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        verifyNoInteractions(chatRoomRepository, chatMessageRepository, chatRoomMemberRepository, applicationEventPublisher);
    }

    private static ChatRoomDocument buildGroupRoom(UUID roomId, UUID projectId, String name) {
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setProjectId(projectId);
        room.setRoomType(ChatRoomType.GROUP);
        room.setName(name);
        return room;
    }

    private static ChatMessageDocument buildMessage(
            UUID messageId, UUID roomId, UUID senderAccountId, String content, Instant createdAt) {
        ChatMessageDocument doc = new ChatMessageDocument();
        doc.setId(messageId);
        doc.setRoomId(roomId);
        doc.setSenderAccountId(senderAccountId);
        doc.setSeq(10L);
        doc.setContent(content);
        doc.setAttachmentIds(List.of());
        doc.setCreatedAt(createdAt);
        return doc;
    }

    private static ChatRoomMemberDocument buildMember(UUID roomId, UUID accountId, boolean muted) {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setRoomId(roomId);
        member.setAccountId(accountId);
        member.setRoomRole(ChatRoomRole.MEMBER);
        member.setStatus(ChatMemberStatus.ACTIVE);
        member.setMuted(muted);
        return member;
    }
}
