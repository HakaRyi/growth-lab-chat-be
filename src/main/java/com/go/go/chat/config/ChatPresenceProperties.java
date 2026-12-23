package com.go.go.chat.config;

import com.go.go.chat.enums.ChatPresenceHiddenDisplayMode;
import com.go.go.chat.enums.ChatPresenceLastSeenPolicy;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/** Configuration properties for account Presence, heartbeat TTL, Last Seen policy, and privacy mode. */
@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "app.chat.presence")
public class ChatPresenceProperties {

    @Positive
    private long sessionTtlSeconds = 45;

    @Positive
    private long heartbeatIntervalSeconds = 20;

    @Positive
    private long cleanupIntervalMs = 15000;

    @NotNull
    private ChatPresenceLastSeenPolicy lastSeenPolicy = ChatPresenceLastSeenPolicy.EXACT;

    @NotNull
    private ChatPresenceHiddenDisplayMode hiddenDisplayMode = ChatPresenceHiddenDisplayMode.UNAVAILABLE;

    private Redis redis = new Redis();

    @Getter
    @Setter
    public static class Redis {
        private boolean enabled = false;
    }
}
