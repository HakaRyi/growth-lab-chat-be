package com.go.go.chat.contract;

/** Embedded GIF payload exposed in {@link ChatMessageResponse}. */
public record ChatMessageGifResponse(
        String provider,
        String gifId,
        String title,
        String url,
        String previewUrl,
        int width,
        int height) {
}
