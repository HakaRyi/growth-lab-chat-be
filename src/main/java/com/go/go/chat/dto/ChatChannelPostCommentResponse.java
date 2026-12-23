package com.go.go.chat.dto;

import com.go.go.chat.contract.ChatAttachmentSummaryResponse;
import com.go.go.chat.enums.ChatPostReactionType;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ChatChannelPostCommentResponse(
        UUID commentId,
        UUID postId,
        UUID channelId,
        UUID projectId,
        UUID authorAccountId,
        String authorDisplayName,
        String authorAvatarUrl,
        UUID clientCommentId,
        String content,
        Instant editedAt,
        Instant createdAt,
        UUID parentCommentId,
        UUID replyToCommentId,
        UUID replyToAuthorAccountId,
        String replyToAuthorDisplayName,
        List<ChatAttachmentSummaryResponse> attachments,
        boolean deleted,
        Map<ChatPostReactionType, Long> reactionCounts,
        ChatPostReactionType myReaction) {

    public ChatChannelPostCommentResponse(
            UUID commentId,
            UUID postId,
            UUID channelId,
            UUID projectId,
            UUID authorAccountId,
            String authorDisplayName,
            String authorAvatarUrl,
            UUID clientCommentId,
            String content,
            Instant editedAt,
            Instant createdAt,
            UUID parentCommentId,
            UUID replyToCommentId,
            UUID replyToAuthorAccountId,
            String replyToAuthorDisplayName,
            List<ChatAttachmentSummaryResponse> attachments,
            boolean deleted) {
        this(
                commentId,
                postId,
                channelId,
                projectId,
                authorAccountId,
                authorDisplayName,
                authorAvatarUrl,
                clientCommentId,
                content,
                editedAt,
                createdAt,
                parentCommentId,
                replyToCommentId,
                replyToAuthorAccountId,
                replyToAuthorDisplayName,
                attachments,
                deleted,
                Map.of(),
                null);
    }

    public ChatChannelPostCommentResponse(
            UUID commentId,
            UUID postId,
            UUID channelId,
            UUID projectId,
            UUID authorAccountId,
            String authorDisplayName,
            String authorAvatarUrl,
            UUID clientCommentId,
            String content,
            Instant editedAt,
            Instant createdAt) {
        this(
                commentId,
                postId,
                channelId,
                projectId,
                authorAccountId,
                authorDisplayName,
                authorAvatarUrl,
                clientCommentId,
                content,
                editedAt,
                createdAt,
                null,
                null,
                null,
                null,
                List.of(),
                false);
    }
}
