package com.go.go.chat.dto;

import java.util.Map;
import java.util.UUID;

public record ChatMessageReactionResponse(
        UUID messageId,
        UUID roomId,
        Map<String, Long> reactionCounts,
        String myReaction) {
}
