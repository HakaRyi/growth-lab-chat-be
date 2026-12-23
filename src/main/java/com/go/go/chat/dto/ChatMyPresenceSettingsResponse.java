package com.go.go.chat.dto;

import com.go.go.chat.enums.ChatPresenceHiddenDisplayMode;
import java.time.Instant;
import java.util.UUID;

/** Current caller Presence privacy configuration and live session summary. */
public record ChatMyPresenceSettingsResponse(
        UUID accountId,
        boolean hidden,
        ChatPresenceHiddenDisplayMode hiddenDisplayMode,
        Instant lastSeenAt,
        int activeSessionCount) {
}
