package com.go.go.chat.config;

import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Configuration properties for Channel draft & scheduled post publication ({@code US-CHAT-V2-19}). */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app.chat.channel.schedule")
public class ChatChannelScheduleProperties {

    private boolean enabled = true;

    @Positive
    private long pollIntervalMs = 15000L;

    @Positive
    private int batchSize = 20;

    @Positive
    private long leaseDurationMs = 60000L;

    @Positive
    private int maxRetries = 3;

    @Positive
    private long initialBackoffMs = 5000L;
}
