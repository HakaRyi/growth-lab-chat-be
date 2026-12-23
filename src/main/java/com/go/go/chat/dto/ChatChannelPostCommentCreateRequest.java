package com.go.go.chat.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record ChatChannelPostCommentCreateRequest(
        @NotNull UUID clientCommentId,
        @Size(max = 8000) String content,
        UUID replyToCommentId,
        List<UUID> attachmentIds) {

    public ChatChannelPostCommentCreateRequest(UUID clientCommentId, String content) {
        this(clientCommentId, content, null, null);
    }
}
