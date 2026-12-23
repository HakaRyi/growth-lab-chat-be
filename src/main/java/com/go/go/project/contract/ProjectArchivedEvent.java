package com.go.go.project.contract;

import java.time.Instant;
import java.util.UUID;

public record ProjectArchivedEvent(
        UUID projectId,
        UUID archivedBy,
        Instant occurredAt) {
}
