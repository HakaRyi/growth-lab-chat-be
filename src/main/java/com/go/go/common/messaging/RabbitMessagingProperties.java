package com.go.go.common.messaging;

import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Configuration properties for shared RabbitMQ messaging behavior. */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.messaging.rabbitmq")
public class RabbitMessagingProperties {

    private boolean enabled = false;

    @Positive
    private long publishConfirmTimeoutMs = 5000L;
}
