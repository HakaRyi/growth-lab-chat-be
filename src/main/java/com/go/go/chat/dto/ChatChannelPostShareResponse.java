package com.go.go.chat.dto;

import java.util.UUID;

public record ChatChannelPostShareResponse(
        UUID targetRoomId,
        String targetRoomType,
        UUID createdPostId,
        UUID createdMessageId) {
}
