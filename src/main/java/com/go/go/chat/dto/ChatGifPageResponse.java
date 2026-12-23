package com.go.go.chat.dto;

import java.util.List;

/** Paginated response of GIF items proxied from GIPHY. */
public record ChatGifPageResponse(
        List<ChatGifItemResponse> items,
        int offset,
        int limit,
        int totalCount,
        boolean hasMore) {
}
