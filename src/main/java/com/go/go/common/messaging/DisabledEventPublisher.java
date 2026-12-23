package com.go.go.common.messaging;

import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Fallback {@link EventPublisher} active when {@code app.messaging.rabbitmq.enabled=false}.
 * Keeps Spring dependency injection intact while preventing accidental unguarded publishes.
 */
@Slf4j
@RequiredArgsConstructor
public class DisabledEventPublisher implements EventPublisher {

    private final SensitivePayloadGuard sensitivePayloadGuard;
    private final MessagingMetrics messagingMetrics;

    @Override
    public EventPublishResult publish(
            String exchange,
            String routingKey,
            EventEnvelope<?> eventEnvelope,
            EventPublishOptions publishOptions
    ) {
        Objects.requireNonNull(eventEnvelope, "eventEnvelope must not be null");
        try {
            sensitivePayloadGuard.assertSafe(eventEnvelope.eventType(), eventEnvelope.payload());
        } catch (SensitivePayloadException sensitiveEx) {
            messagingMetrics.incrementSensitivePayloadRejected(eventEnvelope.eventType());
            throw sensitiveEx;
        }
        log.warn("RabbitMQ messaging is disabled (GO_RABBITMQ_ENABLED=false); rejecting publish for eventId={}, eventType={}",
                eventEnvelope.eventId(), eventEnvelope.eventType());
        throw new EventPublishException(
                "RabbitMQ messaging is disabled (app.messaging.rabbitmq.enabled=false)");
    }
}
