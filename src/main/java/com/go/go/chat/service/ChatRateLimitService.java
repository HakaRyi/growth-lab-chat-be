package com.go.go.chat.service;

import com.go.go.chat.enums.ChatRateLimitAction;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Enforces distributed per-account, per-action rate limits backed by Redis atomic counters
 * ({@code US-CHAT-V2-26}).
 */
public interface ChatRateLimitService {

    /** Enforces the configured rate limit for the given action and authenticated account. */
    void enforceLimit(ChatRateLimitAction action, UUID accountId);

    /** Enforces an explicit per-window limit for the given action and authenticated account. */
    void enforceLimit(ChatRateLimitAction action, UUID accountId, int customLimitPerWindow);

    /** Invokes {@link #enforceLimit(ChatRateLimitAction, UUID)} when a rate-limit bean is registered. */
    static void enforceIfAvailable(
            ObjectProvider<ChatRateLimitService> rateLimitServiceProvider,
            ChatRateLimitAction action,
            UUID accountId) {
        ChatRateLimitService rateLimitService =
                rateLimitServiceProvider != null ? rateLimitServiceProvider.getIfAvailable() : null;
        if (rateLimitService != null) {
            rateLimitService.enforceLimit(action, accountId);
        }
    }
}
