package com.go.go.chat.dto;

import com.go.go.chat.enums.ChatBubbleMotion;
import com.go.go.chat.enums.ChatBubbleStyle;
import com.go.go.chat.enums.ChatWallpaperType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** Request payload to update a shared chat room's wallpaper and bubble presentation. */
public record UpdateChatRoomAppearanceRequest(
        @NotNull ChatWallpaperType wallpaperType,
        @Size(max = 64) String wallpaperPresetId,
        UUID wallpaperAttachmentId,
        @Size(max = 16) String derivedAccentColor,
        Boolean wallpaperIsDark,
        @Min(0) @Max(80) Integer wallpaperOverlayOpacity,
        @Min(0) @Max(20) Integer wallpaperBlurPx,
        ChatBubbleStyle bubbleStyle,
        ChatBubbleMotion bubbleMotion) {}
