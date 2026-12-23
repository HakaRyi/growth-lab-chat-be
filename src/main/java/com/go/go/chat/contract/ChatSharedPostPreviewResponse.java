package com.go.go.chat.contract;

import java.time.Instant;
import java.util.UUID;

public record ChatSharedPostPreviewResponse(
        UUID postId,
        SharedPostStatus status,
        UUID channelId,
        UUID projectId,
        String channelName,
        String authorDisplayName,
        String authorAvatarUrl,
        ChatPostCategory postCategory,
        String title,
        String contentPreview,
        Instant createdAt) {
}
