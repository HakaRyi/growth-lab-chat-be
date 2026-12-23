package com.go.go.chat.dto;

import java.util.UUID;

public record ChatRoomMuteResponse(UUID roomId, boolean muted) {
}
