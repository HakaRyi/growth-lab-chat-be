package com.go.go.chat.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration properties for reliable Chat RabbitMQ Consumers (US-CHAT-V2-23). */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.chat.consumer")
public class ChatConsumerProperties {

    private int maxRetries = 3;

    private long initialRetryDelayMs = 2000L;

    private double backoffMultiplier = 2.0;

    private long maxRetryDelayMs = 60000L;

    private long processedEventTtlDays = 7L;

    private int notificationPrefetch = 20;
    private int notificationConcurrency = 2;
    private int notificationMaxConcurrency = 5;

    private int attachmentPrefetch = 5;
    private int attachmentConcurrency = 1;
    private int attachmentMaxConcurrency = 3;

    private int searchPrefetch = 25;
    private int searchConcurrency = 2;
    private int searchMaxConcurrency = 4;
}
