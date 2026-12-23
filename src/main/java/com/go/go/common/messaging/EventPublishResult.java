package com.go.go.common.messaging;

/** Outcome returned after the RabbitMQ broker confirms or rejects a published event. */
public record EventPublishResult(
        String eventId,
        String exchange,
        String routingKey,
        boolean acknowledged,
        String brokerReason
) {

    public static EventPublishResult acked(String eventId, String exchange, String routingKey) {
        return new EventPublishResult(eventId, exchange, routingKey, true, null);
    }

    public static EventPublishResult nacked(
            String eventId,
            String exchange,
            String routingKey,
            String brokerReason
    ) {
        return new EventPublishResult(eventId, exchange, routingKey, false, brokerReason);
    }
}
