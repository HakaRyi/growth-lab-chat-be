package com.go.go.project.contract;

import java.time.Instant;
import java.util.UUID;

public record ProjectMemberAddedEvent(
        UUID projectId,
        UUID accountId,
        UUID addedBy,
        Instant occurredAt) {
}
