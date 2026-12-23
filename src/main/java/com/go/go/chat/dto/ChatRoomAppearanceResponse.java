package com.go.go.chat.dto;

import com.go.go.chat.enums.ChatBubbleMotion;
import com.go.go.chat.enums.ChatBubbleStyle;
import com.go.go.chat.enums.ChatWallpaperType;
import java.time.Instant;
import java.util.UUID;

/** Response payload describing a chat room's shared wallpaper and bubble settings. */
public record ChatRoomAppearanceResponse(
        UUID roomId,
        ChatWallpaperType wallpaperType,
        String wallpaperPresetId,
        UUID wallpaperAttachmentId,
        String wallpaperUrl,
        String derivedAccentColor,
        boolean wallpaperIsDark,
        int wallpaperOverlayOpacity,
        int wallpaperBlurPx,
        ChatBubbleStyle bubbleStyle,
        ChatBubbleMotion bubbleMotion,
        UUID updatedByAccountId,
        Instant updatedAt) {

    public static ChatRoomAppearanceResponse defaultFor(UUID roomId) {
        return new ChatRoomAppearanceResponse(
                roomId,
                ChatWallpaperType.NONE,
                null,
                null,
                null,
                null,
                false,
                0,
                0,
                ChatBubbleStyle.SOLID,
                ChatBubbleMotion.SLIDE,
                null,
                null);
    }
}
