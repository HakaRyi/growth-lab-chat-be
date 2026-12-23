package com.go.go.common.messaging;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Micrometer counters for RabbitMQ publish confirmations, returns, timeouts, and security rejections. */
@Component
@RequiredArgsConstructor
public class MessagingMetrics {

    private final MeterRegistry meterRegistry;

    public void incrementPublishAck(String eventType) {
        meterRegistry.counter("go.messaging.publish.ack", "eventType", safeTag(eventType)).increment();
    }

    public void incrementPublishNack(String eventType) {
        meterRegistry.counter("go.messaging.publish.nack", "eventType", safeTag(eventType)).increment();
    }

    public void incrementPublishReturned(String exchange, String routingKey) {
        meterRegistry.counter(
                "go.messaging.publish.returned",
                "exchange", safeTag(exchange),
                "routingKey", safeTag(routingKey)
        ).increment();
    }

    public void incrementPublishTimeout(String eventType) {
        meterRegistry.counter("go.messaging.publish.timeout", "eventType", safeTag(eventType)).increment();
    }

    public void incrementSensitivePayloadRejected(String eventType) {
        meterRegistry.counter(
                "go.messaging.publish.rejected_sensitive",
                "eventType", safeTag(eventType)
        ).increment();
    }

    public void incrementConsumerAck(String consumerGroup, String eventType) {
        meterRegistry.counter(
                "go.messaging.consumer.ack",
                "consumerGroup", safeTag(consumerGroup),
                "eventType", safeTag(eventType)
        ).increment();
    }

    public void incrementConsumerRetry(String consumerGroup, String eventType) {
        meterRegistry.counter(
                "go.messaging.consumer.retry",
                "consumerGroup", safeTag(consumerGroup),
                "eventType", safeTag(eventType)
        ).increment();
    }

    public void incrementConsumerDlq(String consumerGroup, String eventType) {
        meterRegistry.counter(
                "go.messaging.consumer.dlq",
                "consumerGroup", safeTag(consumerGroup),
                "eventType", safeTag(eventType)
        ).increment();
    }

    public void incrementConsumerDuplicateSkipped(String consumerGroup, String eventType) {
        meterRegistry.counter(
                "go.messaging.consumer.duplicate_skipped",
                "consumerGroup", safeTag(consumerGroup),
                "eventType", safeTag(eventType)
        ).increment();
    }

    public void incrementDlqReplayed(String dlqName) {
        meterRegistry.counter(
                "go.messaging.dlq.replayed",
                "dlq", safeTag(dlqName)
        ).increment();
    }

    private String safeTag(String rawValue) {
        return (rawValue == null || rawValue.isBlank()) ? "unknown" : rawValue;
    }
}
