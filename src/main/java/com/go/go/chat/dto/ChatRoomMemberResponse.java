package com.go.go.chat.dto;

import java.time.Instant;
import java.util.UUID;

public record ChatRoomMemberResponse(
        UUID id,
        UUID roomId,
        UUID accountId,
        String displayName,
        String avatarUrl,
        String roomRole,
        String projectRole,
        String status,
        UUID addedBy,
        UUID approvedBy,
        long lastReadSeq,
        Instant joinedAt) {
}
