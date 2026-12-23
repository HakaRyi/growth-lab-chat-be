package com.go.go.common.messaging;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Standardized event envelope shared across all RabbitMQ producers and consumers.
 *
 * @param eventId unique identifier for idempotency and publisher correlation
 * @param eventType canonical event name (for example {@code chat.message.created})
 * @param aggregateId identifier of the affected domain aggregate
 * @param aggregateType domain aggregate name (for example {@code message}, {@code room})
 * @param occurredAt UTC timestamp when the event occurred
 * @param payload domain event payload (must never contain secrets or tokens)
 * @param version semantic schema version ({@code major.minor}, defaulting to {@code "1.0"})
 */
public record EventEnvelope<T>(
        String eventId,
        String eventType,
        String aggregateId,
        String aggregateType,
        Instant occurredAt,
        T payload,
        String version
) {

    public static final String DEFAULT_VERSION = "1.0";
    private static final Pattern VERSION_PATTERN = Pattern.compile("^\\d+\\.\\d+$");

    public EventEnvelope {
        eventId = requireNonBlank(eventId, "eventId");
        eventType = requireNonBlank(eventType, "eventType");
        aggregateId = requireNonBlank(aggregateId, "aggregateId");
        aggregateType = requireNonBlank(aggregateType, "aggregateType");
        occurredAt = Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        payload = Objects.requireNonNull(payload, "payload must not be null");
        version = requireValidVersion(version);
    }

    public static <T> EventEnvelope<T> of(
            String eventType,
            String aggregateType,
            String aggregateId,
            T payload
    ) {
        return of(eventType, aggregateType, aggregateId, payload, DEFAULT_VERSION);
    }

    public static <T> EventEnvelope<T> of(
            String eventType,
            String aggregateType,
            String aggregateId,
            T payload,
            String version
    ) {
        return new EventEnvelope<>(
                UUID.randomUUID().toString(),
                eventType,
                aggregateId,
                aggregateType,
                Instant.now(),
                payload,
                version
        );
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value.trim();
    }

    private static String requireValidVersion(String version) {
        String normalizedVersion = requireNonBlank(version, "version");
        if (!VERSION_PATTERN.matcher(normalizedVersion).matches()) {
            throw new IllegalArgumentException(
                    "version must match semantic major.minor format (e.g. 1.0), got: " + normalizedVersion);
        }
        return normalizedVersion;
    }
}
