package com.go.go.chat.config;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ChatMetrics {

    private final MeterRegistry meterRegistry;

    public void incrementDbWriteError(String operation) {
        meterRegistry.counter("chat.db.write.errors", "operation", operation).increment();
    }

    public void incrementWsBroadcastError(String eventType) {
        meterRegistry.counter("chat.ws.broadcast.errors", "eventType", eventType).increment();
    }

    public void incrementWsReconnect() {
        meterRegistry.counter("chat.ws.reconnect.count").increment();
    }

    public void incrementRedisFallbackError(String operation) {
        meterRegistry.counter("chat.redis.fallback.errors", "operation", operation).increment();
    }

    public void incrementEventPublishError(String eventType) {
        meterRegistry.counter("chat.event.publish.errors", "eventType", eventType).increment();
    }

    public void incrementCacheHit(String resource) {
        meterRegistry.counter("chat.cache.hits", "resource", resource).increment();
    }

    public void incrementCacheMiss(String resource) {
        meterRegistry.counter("chat.cache.misses", "resource", resource).increment();
    }

    public void incrementCacheInvalidation(String resource) {
        meterRegistry.counter("chat.cache.invalidations", "resource", resource).increment();
    }

    public void incrementRateLimitBlocked(String action) {
        meterRegistry.counter("chat.rate_limit.blocked", "action", action).increment();
    }

    public void incrementRateLimitFallback(String action, String policy) {
        meterRegistry.counter("chat.rate_limit.fallback", "action", action, "policy", policy).increment();
    }

    public void incrementScheduledPostPublished() {
        meterRegistry.counter("chat.channel.schedule.published").increment();
    }

    public void incrementScheduledPostActionRequired() {
        meterRegistry.counter("chat.channel.schedule.action_required").increment();
    }

    public void incrementScheduledPostFailed(String reason) {
        meterRegistry.counter("chat.channel.schedule.failed", "reason", reason).increment();
    }
}
