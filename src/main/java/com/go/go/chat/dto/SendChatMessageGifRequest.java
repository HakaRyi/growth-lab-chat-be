package com.go.go.chat.dto;

/** GIF payload sent when posting a standalone GIPHY GIF message. */
public record SendChatMessageGifRequest(
        String gifId,
        String title,
        String url,
        String previewUrl,
        Integer width,
        Integer height) {
}
