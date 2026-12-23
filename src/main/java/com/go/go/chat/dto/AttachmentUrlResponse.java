package com.go.go.chat.dto;

import java.time.Instant;
import java.util.UUID;

public record AttachmentUrlResponse(
        UUID attachmentId,
        String downloadUrl,
        Instant expiresAt) {
}
