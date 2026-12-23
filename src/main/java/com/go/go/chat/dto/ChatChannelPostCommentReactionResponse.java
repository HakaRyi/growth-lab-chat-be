package com.go.go.chat.dto;

import com.go.go.chat.enums.ChatPostReactionType;
import java.util.Map;
import java.util.UUID;

public record ChatChannelPostCommentReactionResponse(
        UUID postId,
        UUID commentId,
        Map<ChatPostReactionType, Long> reactionCounts,
        ChatPostReactionType myReaction) {
}
