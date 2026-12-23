package com.go.go.project.contract;

import java.time.Instant;
import java.util.UUID;

public record ProjectMembershipRevokedEvent(
        UUID projectId,
        UUID accountId,
        UUID revokedBy,
        Instant occurredAt) {
}
