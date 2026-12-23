package com.go.go.chat.dto;

import java.time.Instant;
import java.util.UUID;

/** Extracted URL reference returned by the in-room shared links endpoint. */
public record ChatSharedLinkResponse(
        UUID messageId,
        long seq,
        String url,
        String domain,
        UUID senderAccountId,
        String senderDisplayName,
        Instant createdAt) {
}
