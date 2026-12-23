package com.go.go.chat.dto;

import jakarta.validation.constraints.NotNull;

/** Request payload to enable or disable hiding the caller's own Presence status (AC-12). */
public record UpdateChatPresenceSettingsRequest(
        @NotNull Boolean hidden) {
}
