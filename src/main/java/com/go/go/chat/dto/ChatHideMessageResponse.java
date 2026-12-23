package com.go.go.chat.dto;

import java.time.Instant;
import java.util.UUID;

/** Response payload returned after hiding a message strictly from the caller's view. */
public record ChatHideMessageResponse(UUID roomId, UUID messageId, Instant hiddenAt) {
}
