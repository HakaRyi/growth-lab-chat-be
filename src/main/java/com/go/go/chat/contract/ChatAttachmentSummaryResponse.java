package com.go.go.chat.contract;

import com.go.go.chat.enums.ChatAttachmentMediaKind;
import java.util.UUID;

public record ChatAttachmentSummaryResponse(
        UUID attachmentId,
        String originalFilename,
        String contentType,
        ChatAttachmentMediaKind mediaKind,
        long sizeBytes) {
}
