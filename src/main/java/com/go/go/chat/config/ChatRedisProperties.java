package com.go.go.chat.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Centralized configuration properties for Chat Module Redis integration, shared cache TTLs,
 * key namespace prefixing, and distributed realtime feature flags ({@code GOP-62} / {@code GOP-63}).
 */
@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "app.chat.redis")
public class ChatRedisProperties {

    @NotBlank
    private String keyPrefix = "go:chat";

    private Cache cache = new Cache();

    private Realtime realtime = new Realtime();

    private Typing typing = new Typing();

    @Getter
    @Setter
    public static class Cache {
        private boolean enabled = false;

        @Positive
        private long roomMetadataTtlSeconds = 300;
    }

    @Getter
    @Setter
    public static class Realtime {
        private boolean enabled = false;

        @Positive
        private long sessionTtlSeconds = 120;

        /** Optional explicit instance identifier; blank auto-generates a unique per-process ID. */
        private String instanceId;
    }

    @Getter
    @Setter
    public static class Typing {
        private boolean enabled = true;

        @Positive
        private long ttlSeconds = 5;
    }
}
