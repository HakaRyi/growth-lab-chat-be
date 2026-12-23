package com.go.go.chat.dto;

import java.util.Map;
import java.util.UUID;

public record ChatMessageReactionChangedEvent(
        UUID messageId,
        UUID roomId,
        UUID actorAccountId,
        String reactionType,
        Map<String, Long> reactionCounts) {
}
