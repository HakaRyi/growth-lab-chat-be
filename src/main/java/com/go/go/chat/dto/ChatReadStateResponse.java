package com.go.go.chat.dto;

import java.util.UUID;

public record ChatReadStateResponse(
        UUID roomId,
        long lastReadSeq,
        long roomLastSeq,
        long unreadCount) {
}
