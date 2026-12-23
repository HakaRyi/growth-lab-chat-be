package com.go.go.chat.dto;

import jakarta.validation.constraints.Size;

public record ChatChannelPostCommentUpdateRequest(
        @Size(max = 8000) String content) {
}
