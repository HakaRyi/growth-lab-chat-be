package com.go.go.chat.dto;

import com.go.go.chat.enums.ChatPostReactionType;
import java.util.Map;
import java.util.UUID;

public record ChatChannelPostReactionResponse(
        UUID postId,
        Map<ChatPostReactionType, Long> reactionCounts,
        ChatPostReactionType myReaction) {
}
