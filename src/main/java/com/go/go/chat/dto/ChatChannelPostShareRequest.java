package com.go.go.chat.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ChatChannelPostShareRequest(
        @NotNull UUID clientShareId,
        @NotNull UUID targetRoomId,
        String comment) {
}
