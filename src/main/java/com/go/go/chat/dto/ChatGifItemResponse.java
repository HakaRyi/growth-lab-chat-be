package com.go.go.chat.dto;

/** Normalized GIF entry returned by the Chat GIF picker endpoints. */
public record ChatGifItemResponse(
        String gifId,
        String title,
        String url,
        String previewUrl,
        int width,
        int height) {
}
