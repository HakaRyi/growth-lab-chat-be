package com.go.go.chat.dto;

import com.go.go.chat.enums.ChatAttachmentMediaKind;
import java.time.Instant;
import java.util.UUID;

/**
 * Response item describing an attached image or document message attachment visible in a Chat room.
 */
public record ChatRoomAttachmentItemResponse(
        UUID attachmentId,
        UUID messageId,
        long messageSeq,
        UUID senderAccountId,
        String originalFilename,
        String contentType,
        ChatAttachmentMediaKind mediaKind,
        long sizeBytes,
        Instant createdAt,
        String downloadUrl) {}
