package com.go.go.chat.config;

import com.go.go.chat.enums.ChatRateLimitAction;
import com.go.go.chat.enums.ChatRateLimitFallbackPolicy;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Externalized configuration for distributed Redis rate limiting and fallback behavior
 * across sensitive Chat Module APIs ({@code US-CHAT-V2-26}).
 */
@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "app.chat.rate-limit")
public class ChatRateLimitProperties {

    private boolean enabled = true;

    @Positive
    private long windowSeconds = 60L;

    @NotNull
    private ChatRateLimitFallbackPolicy fallbackPolicy = ChatRateLimitFallbackPolicy.LOCAL_FALLBACK;

    @Positive
    private int messageSendPerMinute = 60;

    @Positive
    private int attachmentUploadPerMinute = 20;

    @Positive
    private int channelPostCreatePerMinute = 15;

    @Positive
    private int inviteCreatePerMinute = 10;

    @Positive
    private int inviteRedeemPerMinute = 20;

    /** Resolves the configured maximum requests per window for the given Chat action. */
    public int resolveLimitFor(ChatRateLimitAction action) {
        if (action == null) {
            return 0;
        }
        return switch (action) {
            case MESSAGE_SEND -> messageSendPerMinute;
            case ATTACHMENT_UPLOAD -> attachmentUploadPerMinute;
            case CHANNEL_POST_CREATE -> channelPostCreatePerMinute;
            case INVITE_CREATE -> inviteCreatePerMinute;
            case INVITE_REDEEM -> inviteRedeemPerMinute;
        };
    }
}
