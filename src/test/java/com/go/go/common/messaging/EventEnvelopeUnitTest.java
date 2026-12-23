package com.go.go.common.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EventEnvelopeUnitTest {

    @Test
    void factoryCreatesEnvelopeWithAllSevenRequiredFieldsAndDefaultVersion() {
        Map<String, Object> samplePayload = Map.of("roomId", "room-1", "messageId", "msg-1");

        EventEnvelope<Map<String, Object>> eventEnvelope = EventEnvelope.of(
                "chat.message.created",
                "message",
                "msg-1",
                samplePayload
        );

        assertThat(eventEnvelope.eventId()).isNotBlank();
        assertThat(eventEnvelope.eventType()).isEqualTo("chat.message.created");
        assertThat(eventEnvelope.aggregateType()).isEqualTo("message");
        assertThat(eventEnvelope.aggregateId()).isEqualTo("msg-1");
        assertThat(eventEnvelope.occurredAt()).isNotNull();
        assertThat(eventEnvelope.payload()).isEqualTo(samplePayload);
        assertThat(eventEnvelope.version()).isEqualTo(EventEnvelope.DEFAULT_VERSION);
    }

    @Test
    void factoryAcceptsExplicitSemanticVersion() {
        EventEnvelope<String> eventEnvelope = EventEnvelope.of(
                "chat.message.updated",
                "message",
                "msg-2",
                "edited-body",
                "2.1"
        );

        assertThat(eventEnvelope.version()).isEqualTo("2.1");
    }

    @Test
    void constructorRejectsInvalidVersionFormatOrMissingRequiredFields() {
        Instant occurredAt = Instant.now();

        assertThatThrownBy(() -> new EventEnvelope<>(
                "evt-1", "chat.message.created", "msg-1", "message", occurredAt, "body", "v1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("version");

        assertThatThrownBy(() -> new EventEnvelope<>(
                " ", "chat.message.created", "msg-1", "message", occurredAt, "body", "1.0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("eventId");

        assertThatThrownBy(() -> new EventEnvelope<>(
                "evt-1", "chat.message.created", "msg-1", "message", occurredAt, null, "1.0"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("payload");
    }
}
