package com.go.go.chat.dto;

import java.util.List;

public record ChatChannelPostPageResponse(
        List<ChatChannelPostResponse> items,
        String nextCursor) {
}
