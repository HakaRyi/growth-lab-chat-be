package com.go.go.chat.dto;

import jakarta.validation.constraints.NotNull;

public record ChatRoomMuteRequest(@NotNull Boolean muted) {
}
