package com.go.go.chat.messaging;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Safe metadata payload published to RabbitMQ when a chat message is created.
 * Intentionally excludes raw text content so message bodies never leave the store
 * and user-pasted tokens never trigger sensitive-payload rejection.
 */
public record ChatMessageCreatedEventPayload(
        UUID messageId,
        UUID roomId,
        UUID projectId,
        String roomType,
        UUID senderAccountId,
        long seq,
        UUID clientMessageId,
        List<UUID> attachmentIds,
        boolean hasGif,
        boolean mentionAll,
        List<UUID> mentionedAccountIds,
        UUID replyToMessageId,
        Instant createdAt
) {

    public ChatMessageCreatedEventPayload {
        attachmentIds = attachmentIds != null ? List.copyOf(attachmentIds) : List.of();
        mentionedAccountIds = mentionedAccountIds != null ? List.copyOf(mentionedAccountIds) : List.of();
    }
}
