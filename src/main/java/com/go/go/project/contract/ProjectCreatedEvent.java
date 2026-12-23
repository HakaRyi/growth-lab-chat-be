package com.go.go.project.contract;

import java.time.Instant;
import java.util.UUID;

public record ProjectCreatedEvent(
        UUID projectId,
        UUID ownerAccountId,
        String projectName,
        Instant occurredAt) {
}
