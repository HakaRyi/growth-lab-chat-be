package com.go.go.chat.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatMessageGif;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.common.messaging.EventDeliveryMode;
import com.go.go.common.messaging.EventEnvelope;
import com.go.go.common.messaging.EventPublishException;
import com.go.go.common.messaging.EventPublishOptions;
import com.go.go.common.messaging.EventPublishResult;
import com.go.go.common.messaging.EventPublisher;
import com.go.go.common.messaging.SensitivePayloadGuard;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class ChatMessageEventPublisherTest {

    @Mock
    private EventPublisher eventPublisher;

    private SimpleMeterRegistry meterRegistry;
    private ChatMessageEventPublisher chatMessageEventPublisher;
    private SensitivePayloadGuard sensitivePayloadGuard;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        ChatMetrics chatMetrics = new ChatMetrics(meterRegistry);
        chatMessageEventPublisher = new ChatMessageEventPublisher(eventPublisher, chatMetrics);
        sensitivePayloadGuard = new SensitivePayloadGuard(new ObjectMapper());
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishMessageCreated_publishesPersistentEnvelopeWithSafeMetadata() {
        UUID roomId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        UUID senderAccountId = UUID.randomUUID();
        UUID clientMessageId = UUID.randomUUID();
        UUID attachmentId = UUID.randomUUID();
        UUID mentionedAccountId = UUID.randomUUID();
        UUID replyToMessageId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-14T03:00:00Z");

        ChatRoomDocument chatRoom = new ChatRoomDocument();
        chatRoom.setId(roomId);
        chatRoom.setProjectId(projectId);
        chatRoom.setRoomType(ChatRoomType.GROUP);

        ChatMessageDocument savedMessage = new ChatMessageDocument();
        savedMessage.setId(messageId);
        savedMessage.setRoomId(roomId);
        savedMessage.setSenderAccountId(senderAccountId);
        savedMessage.setSeq(42L);
        savedMessage.setClientMessageId(clientMessageId);
        savedMessage.setContent("Secret jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NSJ9.signature");
        savedMessage.setAttachmentIds(List.of(attachmentId));
        savedMessage.setGif(new ChatMessageGif("GIPHY", "abc", "hi", "https://media.giphy.com/abc.gif", null, 200, 200));
        savedMessage.setMentionAll(true);
        savedMessage.setMentionedAccountIds(List.of(mentionedAccountId));
        savedMessage.setReplyToMessageId(replyToMessageId);
        savedMessage.setCreatedAt(createdAt);

        when(eventPublisher.publish(any(), any(), any(), any()))
                .thenReturn(EventPublishResult.acked("evt-1", "go.chat.events", "chat.message.created"));

        chatMessageEventPublisher.publishMessageCreated(chatRoom, savedMessage);

        ArgumentCaptor<EventEnvelope<ChatMessageCreatedEventPayload>> envelopeCaptor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        ArgumentCaptor<EventPublishOptions> optionsCaptor = ArgumentCaptor.forClass(EventPublishOptions.class);

        verify(eventPublisher)
                .publish(
                        eq(ChatMessagingConventions.CHAT_EVENTS_EXCHANGE),
                        eq(ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED),
                        envelopeCaptor.capture(),
                        optionsCaptor.capture());

        EventEnvelope<ChatMessageCreatedEventPayload> publishedEnvelope = envelopeCaptor.getValue();
        assertThat(publishedEnvelope.eventType()).isEqualTo(ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED);
        assertThat(publishedEnvelope.aggregateType()).isEqualTo("message");
        assertThat(publishedEnvelope.aggregateId()).isEqualTo(messageId.toString());
        assertThat(publishedEnvelope.occurredAt()).isEqualTo(createdAt);
        assertThat(publishedEnvelope.version()).isEqualTo(EventEnvelope.DEFAULT_VERSION);
        assertThat(optionsCaptor.getValue().deliveryMode()).isEqualTo(EventDeliveryMode.PERSISTENT);

        ChatMessageCreatedEventPayload publishedPayload = publishedEnvelope.payload();
        assertThat(publishedPayload.messageId()).isEqualTo(messageId);
        assertThat(publishedPayload.roomId()).isEqualTo(roomId);
        assertThat(publishedPayload.projectId()).isEqualTo(projectId);
        assertThat(publishedPayload.roomType()).isEqualTo("GROUP");
        assertThat(publishedPayload.senderAccountId()).isEqualTo(senderAccountId);
        assertThat(publishedPayload.seq()).isEqualTo(42L);
        assertThat(publishedPayload.clientMessageId()).isEqualTo(clientMessageId);
        assertThat(publishedPayload.attachmentIds()).containsExactly(attachmentId);
        assertThat(publishedPayload.hasGif()).isTrue();
        assertThat(publishedPayload.mentionAll()).isTrue();
        assertThat(publishedPayload.mentionedAccountIds()).containsExactly(mentionedAccountId);
        assertThat(publishedPayload.replyToMessageId()).isEqualTo(replyToMessageId);
        assertThat(publishedPayload.createdAt()).isEqualTo(createdAt);

        assertThatCode(() -> sensitivePayloadGuard.assertSafe(publishedEnvelope.eventType(), publishedPayload))
                .doesNotThrowAnyException();
    }

    @Test
    void publishMessageCreated_whenEventPublisherFails_swallowsErrorAndIncrementsMetric() {
        UUID roomId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();

        ChatRoomDocument chatRoom = new ChatRoomDocument();
        chatRoom.setId(roomId);
        chatRoom.setRoomType(ChatRoomType.DM);

        ChatMessageDocument savedMessage = new ChatMessageDocument();
        savedMessage.setId(messageId);
        savedMessage.setRoomId(roomId);
        savedMessage.setSenderAccountId(UUID.randomUUID());
        savedMessage.setSeq(7L);
        savedMessage.setCreatedAt(Instant.now());

        when(eventPublisher.publish(any(), any(), any(), any()))
                .thenThrow(new EventPublishException("RabbitMQ broker unreachable"));

        assertThatCode(() -> chatMessageEventPublisher.publishMessageCreated(chatRoom, savedMessage))
                .doesNotThrowAnyException();

        double errorCount = meterRegistry
                .counter("chat.event.publish.errors", "eventType", ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED)
                .count();
        assertThat(errorCount).isEqualTo(1.0);
    }
}
