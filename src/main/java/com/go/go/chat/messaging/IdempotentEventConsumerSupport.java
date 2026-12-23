package com.go.go.chat.messaging;

import com.go.go.chat.config.ChatConsumerProperties;
import com.go.go.chat.entities.ProcessedEventDocument;
import com.go.go.common.messaging.EventEnvelope;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Records processed RabbitMQ {@code eventId}s per consumer group using a unique MongoDB index
 * so duplicate deliveries are safely skipped and failed attempts never leave stale marks (AC-08, AC-09).
 */
@Component
@RequiredArgsConstructor
public class IdempotentEventConsumerSupport {

    private static final long DEFAULT_PROCESSED_EVENT_TTL_DAYS = 7L;

    private final MongoTemplate mongoTemplate;
    private final ObjectProvider<ChatConsumerProperties> consumerPropertiesProvider;

    public boolean tryAcquireProcessing(String consumerGroup, EventEnvelope<?> eventEnvelope) {
        if (consumerGroup == null
                || consumerGroup.isBlank()
                || eventEnvelope == null
                || eventEnvelope.eventId() == null
                || eventEnvelope.eventId().isBlank()) {
            throw new IllegalArgumentException("consumerGroup and eventEnvelope.eventId are required");
        }

        ChatConsumerProperties consumerProperties =
                consumerPropertiesProvider != null ? consumerPropertiesProvider.getIfAvailable() : null;
        long ttlDays = consumerProperties != null && consumerProperties.getProcessedEventTtlDays() > 0
                ? consumerProperties.getProcessedEventTtlDays()
                : DEFAULT_PROCESSED_EVENT_TTL_DAYS;

        Instant processedAt = Instant.now();
        Instant expiresAt = processedAt.plus(Duration.ofDays(ttlDays));

        ProcessedEventDocument processedEvent = new ProcessedEventDocument();
        processedEvent.setId(UUID.randomUUID());
        processedEvent.setEventId(eventEnvelope.eventId().trim());
        processedEvent.setConsumerGroup(consumerGroup.trim());
        processedEvent.setEventType(eventEnvelope.eventType());
        processedEvent.setProcessedAt(processedAt);
        processedEvent.setExpiresAt(expiresAt);

        try {
            mongoTemplate.insert(processedEvent);
            return true;
        } catch (DuplicateKeyException duplicateEvent) {
            return false;
        }
    }

    /** Removes the idempotency record when a consumer attempt fails before side effects complete (AC-09). */
    public void releaseProcessing(String consumerGroup, String eventId) {
        if (consumerGroup == null || consumerGroup.isBlank() || eventId == null || eventId.isBlank()) {
            return;
        }
        Query releaseQuery = new Query(Criteria.where("eventId")
                .is(eventId.trim())
                .and("consumerGroup")
                .is(consumerGroup.trim()));
        mongoTemplate.remove(releaseQuery, ProcessedEventDocument.class);
    }
}
