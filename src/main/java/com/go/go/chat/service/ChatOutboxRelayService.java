package com.go.go.chat.service;

import com.go.go.chat.config.ChatOutboxProperties;
import com.go.go.chat.entities.ChatOutboxEventDocument;
import com.go.go.chat.enums.ChatOutboxStatus;
import com.go.go.chat.repository.ChatOutboxEventRepository;
import com.go.go.common.messaging.EventDeliveryMode;
import com.go.go.common.messaging.EventEnvelope;
import com.go.go.common.messaging.EventPublishException;
import com.go.go.common.messaging.EventPublishOptions;
import com.go.go.common.messaging.EventPublishResult;
import com.go.go.common.messaging.EventPublisher;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Claims due {@code outbox_events} documents and relays them to RabbitMQ through {@link EventPublisher}
 * with correlated publisher confirmation and exponential backoff retry ({@code US-CHAT-V2-22}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatOutboxRelayService {

    private static final int MAX_ERROR_LENGTH = 500;
    private static final int MAX_BACKOFF_SHIFT = 10;

    private final ChatOutboxEventRepository outboxEventRepository;
    private final EventPublisher eventPublisher;
    private final ChatOutboxProperties outboxProperties;

    /**
     * Claims and attempts to publish up to {@code app.chat.outbox.batch-size} ready outbox events.
     *
     * @return count of events confirmed as {@link ChatOutboxStatus#PUBLISHED}
     */
    public int relayPendingBatch() {
        int publishedCount = 0;
        int batchSize = outboxProperties.getBatchSize();

        for (int index = 0; index < batchSize; index++) {
            Instant claimTime = Instant.now();
            Instant leaseUntil = claimTime.plusMillis(outboxProperties.getLeaseDurationMs());
            Optional<ChatOutboxEventDocument> claimedOpt =
                    outboxEventRepository.claimNextReadyEvent(claimTime, leaseUntil);
            if (claimedOpt.isEmpty()) {
                break;
            }
            if (publishSingleEvent(claimedOpt.get())) {
                publishedCount++;
            }
        }
        return publishedCount;
    }

    private boolean publishSingleEvent(ChatOutboxEventDocument doc) {
        try {
            EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                    doc.getEventId(),
                    doc.getEventType(),
                    doc.getAggregateId(),
                    doc.getAggregateType(),
                    doc.getOccurredAt(),
                    doc.getPayload() == null ? Map.of() : doc.getPayload(),
                    doc.getVersion());

            EventPublishOptions options =
                    EventPublishOptions.of(EventDeliveryMode.PERSISTENT, doc.getCorrelationId());
            EventPublishResult result =
                    eventPublisher.publish(doc.getExchange(), doc.getRoutingKey(), envelope, options);
            if (!result.acknowledged()) {
                throw new EventPublishException(
                        "RabbitMQ publish was not acknowledged for eventId=" + doc.getEventId());
            }

            doc.setStatus(ChatOutboxStatus.PUBLISHED);
            doc.setPublishedAt(Instant.now());
            doc.setLeaseExpiresAt(null);
            doc.setLastError(null);
            outboxEventRepository.save(doc);
            return true;
        } catch (RuntimeException ex) {
            handlePublishFailure(doc, ex);
            return false;
        }
    }

    private void handlePublishFailure(ChatOutboxEventDocument doc, RuntimeException ex) {
        int nextRetryCount = doc.getRetryCount() + 1;
        Instant failureTime = Instant.now();
        doc.setRetryCount(nextRetryCount);
        doc.setLeaseExpiresAt(null);
        doc.setLastError(summarizeError(ex));

        if (nextRetryCount >= outboxProperties.getMaxRetries()) {
            doc.setStatus(ChatOutboxStatus.FAILED);
            log.error(
                    "Outbox event exceeded maxRetries ({}): eventId={}, routingKey={}, error={}",
                    outboxProperties.getMaxRetries(),
                    doc.getEventId(),
                    doc.getRoutingKey(),
                    doc.getLastError());
        } else {
            long delayMs = computeBackoffMillis(nextRetryCount);
            doc.setStatus(ChatOutboxStatus.PENDING);
            doc.setNextAttemptAt(failureTime.plusMillis(delayMs));
            log.warn(
                    "Outbox event publish failed (retry {}/{} in {}ms): eventId={}, routingKey={}, error={}",
                    nextRetryCount,
                    outboxProperties.getMaxRetries(),
                    delayMs,
                    doc.getEventId(),
                    doc.getRoutingKey(),
                    doc.getLastError());
        }
        outboxEventRepository.save(doc);
    }

    private long computeBackoffMillis(int retryCount) {
        int shift = Math.min(Math.max(retryCount - 1, 0), MAX_BACKOFF_SHIFT);
        return outboxProperties.getInitialBackoffMs() * (1L << shift);
    }

    private static String summarizeError(Throwable ex) {
        String rawMessage = ex.getMessage();
        String base = (rawMessage == null || rawMessage.isBlank())
                ? ex.getClass().getSimpleName()
                : ex.getClass().getSimpleName() + ": " + rawMessage.trim();
        return base.length() <= MAX_ERROR_LENGTH ? base : base.substring(0, MAX_ERROR_LENGTH);
    }
}
