package com.go.go.chat.contract;

import java.util.UUID;

/** Internal domain event emitted when a room's non-authoritative metadata changes and its cache must be invalidated. */
public record ChatRoomMetadataChangedEvent(UUID roomId) {
}
