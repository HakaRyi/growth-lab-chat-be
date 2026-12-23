package com.go.go.common.messaging;

import java.util.UUID;

/** Options controlling delivery durability and tracing metadata for a published event. */
public record EventPublishOptions(
        EventDeliveryMode deliveryMode,
        String correlationId
) {

    public EventPublishOptions {
        deliveryMode = deliveryMode == null ? EventDeliveryMode.PERSISTENT : deliveryMode;
        correlationId = (correlationId == null || correlationId.isBlank())
                ? UUID.randomUUID().toString()
                : correlationId.trim();
    }

    public static EventPublishOptions persistent() {
        return new EventPublishOptions(EventDeliveryMode.PERSISTENT, null);
    }

    public static EventPublishOptions nonPersistent() {
        return new EventPublishOptions(EventDeliveryMode.NON_PERSISTENT, null);
    }

    public static EventPublishOptions of(EventDeliveryMode deliveryMode, String correlationId) {
        return new EventPublishOptions(deliveryMode, correlationId);
    }
}
