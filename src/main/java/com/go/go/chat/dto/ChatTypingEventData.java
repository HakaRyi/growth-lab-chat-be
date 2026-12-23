package com.go.go.chat.dto;

import java.util.UUID;

/** Realtime payload broadcast to room subscribers when a member starts or stops typing. */
public record ChatTypingEventData(UUID roomId, UUID accountId, String displayName, boolean typing) {
}
