package com.go.go.chat.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Safe metadata preview returned when a user opens a tokenized Group Invitation Link
 * ({@code GOP-50 / US-CHAT-V2-12}). Never includes raw invite tokens.
 */
public record ChatGroupInvitePreviewResponse(
        UUID roomId,
        UUID projectId,
        String name,
        String description,
        int activeMemberCount,
        boolean requireApproval,
        boolean archived,
        boolean isDefault,
        String membershipStatus,
        String avatarUrl,
        Instant expiresAt,
        Integer maxUses,
        int usedCount
) {
}
