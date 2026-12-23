package com.go.go.auth.contract;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain event contract emitted when an account is disabled ({@code is_enabled: true -> false}).
 *
 * <p>Contract defined in Phase 0; the Core publisher will be wired in the dedicated Admin Disable
 * ticket. Phase 1 WebSocket/event listeners must not assume Core already emits this event.
 */
public record AccountDisabledEvent(
        UUID accountId,
        UUID disabledBy,
        Instant occurredAt) {
}
