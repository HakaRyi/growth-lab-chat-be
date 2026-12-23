package com.go.go.chat.dto;

import java.time.Instant;
import java.util.UUID;

public record AttachmentPresignResponse(
        UUID attachmentId,
        String uploadUrl,
        String storageKey,
        Instant expiresAt) {
}
