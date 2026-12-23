package com.go.go.common.messaging;

/** Standard AMQP header names attached to every published event message. */
public final class EventHeaders {

    public static final String EVENT_ID = "x-event-id";
    public static final String EVENT_TYPE = "x-event-type";
    public static final String EVENT_VERSION = "x-event-version";
    public static final String AGGREGATE_TYPE = "x-aggregate-type";
    public static final String AGGREGATE_ID = "x-aggregate-id";
    public static final String CORRELATION_ID = "x-correlation-id";

    private EventHeaders() {
    }
}
