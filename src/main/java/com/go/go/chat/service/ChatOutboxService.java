package com.go.go.chat.service;

import com.go.go.chat.config.ChatOutboxConfig.ChatMongoTransactionRunner;
import com.go.go.chat.config.ChatOutboxProperties;
import com.go.go.chat.entities.ChatOutboxEventDocument;
import com.go.go.chat.enums.ChatOutboxStatus;
import com.go.go.chat.repository.ChatOutboxEventRepository;
import com.go.go.common.messaging.EventEnvelope;
import com.go.go.common.messaging.SensitivePayloadGuard;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Coordinates atomic MongoDB Replica Set writes and {@code outbox_events} persistence
 * ({@code US-CHAT-V2-22}), enforcing payload safety before saving to the outbox.
 */
@Service
@RequiredArgsConstructor
public class ChatOutboxService {

    private final ChatOutboxEventRepository outboxEventRepository;
    private final SensitivePayloadGuard sensitivePayloadGuard;
    private final ChatOutboxProperties outboxProperties;
    private final ObjectProvider<ChatMongoTransactionRunner> transactionRunnerProvider;

    public boolean isEnabled() {
        return outboxProperties.isEnabled();
    }

    /**
     * Executes {@code action} inside a MongoDB Replica Set transaction when
     * {@code app.chat.outbox.transactions-enabled=true}; otherwise executes directly.
     */
    public <T> T executeAtomically(Supplier<T> action) {
        Objects.requireNonNull(action, "action must not be null");
        if (!outboxProperties.isTransactionsEnabled()) {
            return action.get();
        }
        ChatMongoTransactionRunner runner = transactionRunnerProvider.getIfAvailable();
        if (runner == null) {
            throw new IllegalStateException(
                    "ChatMongoTransactionRunner bean is missing while app.chat.outbox.transactions-enabled=true");
        }
        return runner.runInTransaction(action);
    }

    /** Validates and persists an outbox event document inside the active MongoDB write/transaction. */
    public ChatOutboxEventDocument enqueue(
            String exchange,
            String routingKey,
            EventEnvelope<Map<String, Object>> envelope,
            String correlationId) {
        Objects.requireNonNull(envelope, "envelope must not be null");
        if (exchange == null || exchange.isBlank()) {
            throw new IllegalArgumentException("exchange must not be blank");
        }
        if (routingKey == null || routingKey.isBlank()) {
            throw new IllegalArgumentException("routingKey must not be blank");
        }

        sensitivePayloadGuard.assertSafe(envelope.eventType(), envelope.payload());

        Instant now = Instant.now();
        ChatOutboxEventDocument doc = new ChatOutboxEventDocument();
        doc.setId(UUID.randomUUID());
        doc.setEventId(envelope.eventId());
        doc.setExchange(exchange.trim());
        doc.setRoutingKey(routingKey.trim());
        doc.setEventType(envelope.eventType());
        doc.setAggregateType(envelope.aggregateType());
        doc.setAggregateId(envelope.aggregateId());
        doc.setVersion(envelope.version());
        doc.setCorrelationId(correlationId == null || correlationId.isBlank() ? null : correlationId.trim());
        doc.setPayload(new LinkedHashMap<>(envelope.payload()));
        doc.setOccurredAt(envelope.occurredAt());
        doc.setStatus(ChatOutboxStatus.PENDING);
        doc.setRetryCount(0);
        doc.setNextAttemptAt(now);
        doc.setCreatedAt(now);
        return outboxEventRepository.save(doc);
    }
}
