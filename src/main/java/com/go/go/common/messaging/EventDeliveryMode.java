package com.go.go.common.messaging;

import org.springframework.amqp.core.MessageDeliveryMode;

/** Delivery durability policy for published domain events. */
public enum EventDeliveryMode {
    PERSISTENT(MessageDeliveryMode.PERSISTENT),
    NON_PERSISTENT(MessageDeliveryMode.NON_PERSISTENT);

    private final MessageDeliveryMode amqpDeliveryMode;

    EventDeliveryMode(MessageDeliveryMode amqpDeliveryMode) {
        this.amqpDeliveryMode = amqpDeliveryMode;
    }

    public MessageDeliveryMode toAmqpDeliveryMode() {
        return amqpDeliveryMode;
    }
}
