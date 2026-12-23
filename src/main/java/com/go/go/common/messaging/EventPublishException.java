package com.go.go.common.messaging;

/** Raised when publishing an event to RabbitMQ fails or times out awaiting broker confirmation. */
public class EventPublishException extends RuntimeException {

    public EventPublishException(String message) {
        super(message);
    }

    public EventPublishException(String message, Throwable cause) {
        super(message, cause);
    }
}
