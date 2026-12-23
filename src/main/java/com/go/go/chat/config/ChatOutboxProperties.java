package com.go.go.chat.config;

import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Configuration properties for the MongoDB Transactional Outbox pattern ({@code US-CHAT-V2-22}). */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.chat.outbox")
public class ChatOutboxProperties {

    private boolean enabled = false;

    private boolean transactionsEnabled = false;

    @Positive
    private long pollIntervalMs = 1000L;

    @Positive
    private int batchSize = 50;

    @Positive
    private int maxRetries = 5;

    @Positive
    private long initialBackoffMs = 1000L;

    @Positive
    private long leaseDurationMs = 30000L;
}
