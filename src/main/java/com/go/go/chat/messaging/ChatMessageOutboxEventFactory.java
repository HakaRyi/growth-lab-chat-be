package com.go.go.chat.messaging;

import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.common.messaging.EventEnvelope;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Builds safe metadata {@link EventEnvelope} payloads for chat message lifecycle events
 * persisted into {@code outbox_events} without exposing raw message content.
 */
public final class ChatMessageOutboxEventFactory {

    private static final String AGGREGATE_TYPE_MESSAGE = "message";

    private ChatMessageOutboxEventFactory() {
    }

    public static EventEnvelope<Map<String, Object>> buildMessageCreatedEnvelope(
            ChatRoomDocument chatRoom, ChatMessageDocument savedMessage) {
        validateInputs(chatRoom, savedMessage);
        Instant createdAt = savedMessage.getCreatedAt() != null ? savedMessage.getCreatedAt() : Instant.now();

        Map<String, Object> messageCreatedPayload = buildBaseMessageMetadata(chatRoom, savedMessage);
        if (savedMessage.getClientMessageId() != null) {
            messageCreatedPayload.put("clientMessageId", savedMessage.getClientMessageId().toString());
        }
        messageCreatedPayload.put("attachmentIds", toUuidStrings(savedMessage.getAttachmentIds()));
        messageCreatedPayload.put("hasGif", savedMessage.getGif() != null);
        messageCreatedPayload.put("mentionAll", savedMessage.isMentionAll());
        messageCreatedPayload.put("mentionedAccountIds", toUuidStrings(savedMessage.getMentionedAccountIds()));
        if (savedMessage.getReplyToMessageId() != null) {
            messageCreatedPayload.put("replyToMessageId", savedMessage.getReplyToMessageId().toString());
        }
        messageCreatedPayload.put("createdAt", createdAt.toString());

        return buildEnvelope(
                ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED,
                savedMessage.getId(),
                createdAt,
                messageCreatedPayload);
    }

    public static EventEnvelope<Map<String, Object>> buildMessageEditedEnvelope(
            ChatRoomDocument chatRoom, ChatMessageDocument savedMessage) {
        validateInputs(chatRoom, savedMessage);
        Instant editedAt = savedMessage.getEditedAt() != null ? savedMessage.getEditedAt() : Instant.now();

        Map<String, Object> messageEditedPayload = buildBaseMessageMetadata(chatRoom, savedMessage);
        messageEditedPayload.put("mentionAll", savedMessage.isMentionAll());
        messageEditedPayload.put("mentionedAccountIds", toUuidStrings(savedMessage.getMentionedAccountIds()));
        messageEditedPayload.put("editedAt", editedAt.toString());

        return buildEnvelope(
                ChatMessagingConventions.ROUTING_KEY_MESSAGE_EDITED,
                savedMessage.getId(),
                editedAt,
                messageEditedPayload);
    }

    public static EventEnvelope<Map<String, Object>> buildMessageRevokedEnvelope(
            ChatRoomDocument chatRoom, ChatMessageDocument savedMessage, UUID revokedByAccountId, boolean wasPinned) {
        validateInputs(chatRoom, savedMessage);
        Instant revokedAt = savedMessage.getRevokedAt() != null ? savedMessage.getRevokedAt() : Instant.now();

        Map<String, Object> messageRevokedPayload = buildBaseMessageMetadata(chatRoom, savedMessage);
        if (revokedByAccountId != null) {
            messageRevokedPayload.put("revokedBy", revokedByAccountId.toString());
        }
        messageRevokedPayload.put("wasPinned", wasPinned);
        messageRevokedPayload.put("revokedAt", revokedAt.toString());

        return buildEnvelope(
                ChatMessagingConventions.ROUTING_KEY_MESSAGE_REVOKED,
                savedMessage.getId(),
                revokedAt,
                messageRevokedPayload);
    }

    private static void validateInputs(ChatRoomDocument chatRoom, ChatMessageDocument savedMessage) {
        Objects.requireNonNull(chatRoom, "chatRoom must not be null");
        Objects.requireNonNull(savedMessage, "savedMessage must not be null");
        Objects.requireNonNull(savedMessage.getId(), "savedMessage.id must not be null");
        Objects.requireNonNull(savedMessage.getRoomId(), "savedMessage.roomId must not be null");
        Objects.requireNonNull(savedMessage.getSenderAccountId(), "savedMessage.senderAccountId must not be null");
    }

    private static Map<String, Object> buildBaseMessageMetadata(
            ChatRoomDocument chatRoom, ChatMessageDocument savedMessage) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("messageId", savedMessage.getId().toString());
        metadata.put("roomId", savedMessage.getRoomId().toString());
        if (chatRoom.getProjectId() != null) {
            metadata.put("projectId", chatRoom.getProjectId().toString());
        }
        if (chatRoom.getRoomType() != null) {
            metadata.put("roomType", chatRoom.getRoomType().name());
        }
        metadata.put("senderAccountId", savedMessage.getSenderAccountId().toString());
        metadata.put("seq", savedMessage.getSeq());
        return metadata;
    }

    private static List<String> toUuidStrings(List<UUID> accountOrAttachmentIds) {
        if (accountOrAttachmentIds == null || accountOrAttachmentIds.isEmpty()) {
            return List.of();
        }
        return accountOrAttachmentIds.stream()
                .filter(Objects::nonNull)
                .map(UUID::toString)
                .toList();
    }

    private static EventEnvelope<Map<String, Object>> buildEnvelope(
            String routingKey, UUID messageId, Instant occurredAt, Map<String, Object> eventPayload) {
        return new EventEnvelope<>(
                UUID.randomUUID().toString(),
                routingKey,
                messageId.toString(),
                AGGREGATE_TYPE_MESSAGE,
                occurredAt,
                eventPayload,
                EventEnvelope.DEFAULT_VERSION);
    }
}
