package com.go.go.chat.dto;

import java.util.UUID;

/** STOMP payload sent by a client to signal typing activity in a chat room. */
public record ChatTypingRequest(UUID roomId, boolean typing) {
}
