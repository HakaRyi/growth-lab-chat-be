package com.go.go.chat.messaging;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.common.messaging.EventEnvelope;
import com.go.go.common.messaging.EventPublishOptions;
import com.go.go.common.messaging.EventPublisher;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Publishes {@code chat.message.created} domain events through the shared {@link EventPublisher}. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatMessageEventPublisher {

    private static final String AGGREGATE_TYPE_MESSAGE = "message";

    private final EventPublisher eventPublisher;
    private final ChatMetrics chatMetrics;

    /**
     * Publishes safe message-creation metadata to the shared Chat RabbitMQ exchange.
     * Any broker or serialization error is logged and counted without failing the user's send request.
     */
    public void publishMessageCreated(ChatRoomDocument chatRoom, ChatMessageDocument savedMessage) {
        if (chatRoom == null || savedMessage == null || savedMessage.getId() == null) {
            return;
        }

        Instant occurredAt = savedMessage.getCreatedAt() != null ? savedMessage.getCreatedAt() : Instant.now();
        String roomTypeName = chatRoom.getRoomType() != null ? chatRoom.getRoomType().name() : null;
        List<UUID> safeAttachmentIds =
                savedMessage.getAttachmentIds() != null ? List.copyOf(savedMessage.getAttachmentIds()) : List.of();
        List<UUID> safeMentionedAccountIds = savedMessage.getMentionedAccountIds() != null
                ? List.copyOf(savedMessage.getMentionedAccountIds())
                : List.of();

        ChatMessageCreatedEventPayload messageCreatedPayload = new ChatMessageCreatedEventPayload(
                savedMessage.getId(),
                savedMessage.getRoomId(),
                chatRoom.getProjectId(),
                roomTypeName,
                savedMessage.getSenderAccountId(),
                savedMessage.getSeq(),
                savedMessage.getClientMessageId(),
                safeAttachmentIds,
                savedMessage.getGif() != null,
                savedMessage.isMentionAll(),
                safeMentionedAccountIds,
                savedMessage.getReplyToMessageId(),
                occurredAt);

        EventEnvelope<ChatMessageCreatedEventPayload> eventEnvelope = new EventEnvelope<>(
                UUID.randomUUID().toString(),
                ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED,
                savedMessage.getId().toString(),
                AGGREGATE_TYPE_MESSAGE,
                occurredAt,
                messageCreatedPayload,
                EventEnvelope.DEFAULT_VERSION);

        try {
            eventPublisher.publish(
                    ChatMessagingConventions.CHAT_EVENTS_EXCHANGE,
                    ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED,
                    eventEnvelope,
                    EventPublishOptions.persistent());
        } catch (RuntimeException publishError) {
            log.warn(
                    "Failed to publish {} event for roomId={}, messageId={}: {}",
                    ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED,
                    savedMessage.getRoomId(),
                    savedMessage.getId(),
                    publishError.getMessage());
            chatMetrics.incrementEventPublishError(ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED);
        }
    }
}
