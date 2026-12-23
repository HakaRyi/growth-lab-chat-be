package com.go.go.chat.config;

import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Configurable policies and limits for Group Invitation Links ({@code GOP-50 / US-CHAT-V2-12}).
 * Externalized via {@code app.chat.group.invite.*} so Product/Ops can adjust limits without code changes.
 */
@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "app.chat.group.invite")
public class ChatGroupInviteProperties {

    @Positive
    private int defaultExpiryMinutes = 1440;

    @Positive
    private int maxExpiryMinutes = 43200;

    @Positive
    private int maxAllowedUses = 100;

    @Positive
    private int maxActiveLinksPerGroup = 10;

    @Positive
    private int createRateLimitPerMinute = 10;

    @Positive
    private int redeemRateLimitPerMinute = 20;
}
