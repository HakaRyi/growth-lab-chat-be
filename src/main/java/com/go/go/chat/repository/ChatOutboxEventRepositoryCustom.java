package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatOutboxEventDocument;
import java.time.Instant;
import java.util.Optional;

/** Custom atomic claim operations for {@link ChatOutboxEventDocument}. */
public interface ChatOutboxEventRepositoryCustom {

    /**
     * Atomically claims the next due {@code PENDING} outbox event (or a {@code PROCESSING}
     * event whose lease has expired) by transitioning it to {@code PROCESSING} with a new lease.
     */
    Optional<ChatOutboxEventDocument> claimNextReadyEvent(Instant now, Instant leaseUntil);
}
