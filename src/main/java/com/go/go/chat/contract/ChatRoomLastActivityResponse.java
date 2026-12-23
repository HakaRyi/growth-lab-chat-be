package com.go.go.chat.contract;

import java.time.Instant;
import java.util.UUID;

/** Compact snapshot of the latest visible activity shown in unified room lists. */
public record ChatRoomLastActivityResponse(
        UUID sourceId,
        String kind,
        UUID senderAccountId,
        String senderDisplayName,
        String previewText,
        Instant occurredAt) {
}
