package com.go.go.chat.service;

import com.go.go.chat.config.ChatGroupInviteProperties;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.config.ChatRateLimitProperties;
import com.go.go.chat.enums.ChatRateLimitAction;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Enforces per-account per-minute rate limits for creating and redeeming Group Invitation Links
 * ({@code GOP-50 AC-15}), delegating to {@link ChatRateLimitService} ({@code US-CHAT-V2-26}).
 */
@Component
public class ChatInviteRateLimiter {

    private final ChatGroupInviteProperties inviteProperties;
    private final ChatRateLimitService rateLimitService;

    public ChatInviteRateLimiter(
            ChatRedisService chatRedisService,
            ChatRedisKeyBuilder keyBuilder,
            ChatGroupInviteProperties inviteProperties) {
        this(
                inviteProperties,
                new ChatRateLimitServiceImpl(
                        chatRedisService,
                        keyBuilder,
                        new ChatRateLimitProperties(),
                        new ChatMetrics(new SimpleMeterRegistry())));
    }

    @Autowired
    public ChatInviteRateLimiter(
            ChatGroupInviteProperties inviteProperties,
            ChatRateLimitService rateLimitService) {
        this.inviteProperties = inviteProperties;
        this.rateLimitService = rateLimitService;
    }

    public void checkCreateLimit(UUID actorId) {
        rateLimitService.enforceLimit(
                ChatRateLimitAction.INVITE_CREATE, actorId, inviteProperties.getCreateRateLimitPerMinute());
    }

    public void checkRedeemLimit(UUID actorId) {
        rateLimitService.enforceLimit(
                ChatRateLimitAction.INVITE_REDEEM, actorId, inviteProperties.getRedeemRateLimitPerMinute());
    }
}
