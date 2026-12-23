package com.go.go.chat.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Response representation of a Group Chat Invitation Link ({@code GOP-50 / US-CHAT-V2-12}).
 * {@code inviteToken} and {@code invitePath} are populated only on creation and omitted when listing.
 */
public record ChatGroupInviteLinkResponse(
        UUID id,
        UUID roomId,
        UUID projectId,
        String tokenPrefix,
        String inviteToken,
        String invitePath,
        UUID createdBy,
        String createdByDisplayName,
        Instant createdAt,
        Instant expiresAt,
        Integer maxUses,
        int usedCount,
        String status,
        Instant revokedAt,
        UUID revokedBy
) {
}
