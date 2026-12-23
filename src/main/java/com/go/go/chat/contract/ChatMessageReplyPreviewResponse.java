package com.go.go.chat.contract;

import java.util.UUID;

/** Lightweight preview of a quoted original message attached to a {@link ChatMessageResponse}. */
public record ChatMessageReplyPreviewResponse(
        UUID messageId,
        long seq,
        UUID senderAccountId,
        String senderDisplayName,
        String contentPreview,
        boolean revoked,
        boolean hiddenForMe) {

    public ChatMessageReplyPreviewResponse(
            UUID messageId,
            long seq,
            UUID senderAccountId,
            String senderDisplayName,
            String contentPreview,
            boolean revoked) {
        this(messageId, seq, senderAccountId, senderDisplayName, contentPreview, revoked, false);
    }
}
