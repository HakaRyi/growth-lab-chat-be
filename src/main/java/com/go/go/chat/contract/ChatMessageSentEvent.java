package com.go.go.chat.contract;

import java.util.UUID;

/**
 * Internal Chat domain event emitted after a message is persisted so ephemeral typing indicators
 * for the sender can be cleared immediately ({@code GOP-45 AC-07}).
 */
public record ChatMessageSentEvent(UUID roomId, UUID projectId, UUID senderAccountId) {
}
