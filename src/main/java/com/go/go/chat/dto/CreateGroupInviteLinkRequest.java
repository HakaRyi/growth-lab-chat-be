package com.go.go.chat.dto;

import jakarta.validation.constraints.Positive;

/**
 * Request body to generate a Group Chat Invitation Link ({@code GOP-50 / US-CHAT-V2-12}).
 */
public record CreateGroupInviteLinkRequest(
        @Positive(message = "expiresInMinutes must be positive")
        Integer expiresInMinutes,
        @Positive(message = "maxUses must be positive")
        Integer maxUses,
        Boolean neverExpires
) {
}
