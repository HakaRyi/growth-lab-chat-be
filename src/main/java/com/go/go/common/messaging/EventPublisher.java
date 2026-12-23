package com.go.go.common.messaging;

/** Shared event publishing abstraction so feature modules never manage RabbitMQ connections directly. */
public interface EventPublisher {

    default EventPublishResult publish(String exchange, String routingKey, EventEnvelope<?> eventEnvelope) {
        return publish(exchange, routingKey, eventEnvelope, EventPublishOptions.persistent());
    }

    EventPublishResult publish(
            String exchange,
            String routingKey,
            EventEnvelope<?> eventEnvelope,
            EventPublishOptions publishOptions
    );
}
