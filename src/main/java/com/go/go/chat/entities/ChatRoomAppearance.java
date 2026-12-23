package com.go.go.chat.entities;

import com.go.go.chat.enums.ChatBubbleMotion;
import com.go.go.chat.enums.ChatBubbleStyle;
import com.go.go.chat.enums.ChatWallpaperType;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Shared room-level wallpaper and bubble presentation settings embedded in {@link ChatRoomDocument}. */
@Getter
@Setter
@NoArgsConstructor
public class ChatRoomAppearance {

    private ChatWallpaperType wallpaperType = ChatWallpaperType.NONE;

    private String wallpaperPresetId;

    private UUID wallpaperAttachmentId;

    /** Hex accent color (e.g. {@code #2563EB}) derived automatically from a custom wallpaper for bubble contrast. */
    private String derivedAccentColor;

    /** Whether a custom wallpaper is predominantly dark, used to adapt bubble and divider contrast. */
    private Boolean wallpaperIsDark;

    private int wallpaperOverlayOpacity;

    private int wallpaperBlurPx;

    private ChatBubbleStyle bubbleStyle = ChatBubbleStyle.SOLID;

    private ChatBubbleMotion bubbleMotion = ChatBubbleMotion.SLIDE;

    private UUID updatedByAccountId;

    private Instant updatedAt;
}
