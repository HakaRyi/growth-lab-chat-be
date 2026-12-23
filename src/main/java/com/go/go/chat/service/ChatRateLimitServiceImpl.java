package com.go.go.chat.service;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.config.ChatRateLimitProperties;
import com.go.go.chat.enums.ChatRateLimitAction;
import com.go.go.chat.enums.ChatRateLimitFallbackPolicy;
import com.go.go.exception.RateLimitExceededException;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Distributed fixed-window rate limiter using atomic Redis counters ({@link ChatRedisService#incrementAtomic})
 * with configurable fallback protection when Redis is unreachable ({@code LOCAL_FALLBACK} or {@code FAIL_CLOSED}).
 */
@Slf4j
@Service
public class ChatRateLimitServiceImpl implements ChatRateLimitService {

    private static final long TTL_SAFETY_BUFFER_SECONDS = 5L;
    private static final int MAX_FALLBACK_ENTRIES = 10_000;

    private final ChatRedisService chatRedisService;
    private final ChatRedisKeyBuilder redisKeyBuilder;
    private final ChatRateLimitProperties rateLimitProperties;
    private final ChatMetrics chatMetrics;
    private final Clock clock;

    private final ConcurrentHashMap<String, AtomicLong> localFallbackCounters = new ConcurrentHashMap<>();

    @Autowired
    public ChatRateLimitServiceImpl(
            ChatRedisService chatRedisService,
            ChatRedisKeyBuilder redisKeyBuilder,
            ChatRateLimitProperties rateLimitProperties,
            ChatMetrics chatMetrics) {
        this(chatRedisService, redisKeyBuilder, rateLimitProperties, chatMetrics, Clock.systemUTC());
    }

    ChatRateLimitServiceImpl(
            ChatRedisService chatRedisService,
            ChatRedisKeyBuilder redisKeyBuilder,
            ChatRateLimitProperties rateLimitProperties,
            ChatMetrics chatMetrics,
            Clock clock) {
        this.chatRedisService = chatRedisService;
        this.redisKeyBuilder = redisKeyBuilder;
        this.rateLimitProperties = rateLimitProperties;
        this.chatMetrics = chatMetrics;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    @Override
    public void enforceLimit(ChatRateLimitAction action, UUID accountId) {
        if (action == null) {
            return;
        }
        enforceLimit(action, accountId, rateLimitProperties.resolveLimitFor(action));
    }

    @Override
    public void enforceLimit(ChatRateLimitAction action, UUID accountId, int customLimitPerWindow) {
        if (!rateLimitProperties.isEnabled()
                || action == null
                || accountId == null
                || customLimitPerWindow <= 0) {
            return;
        }

        long windowSeconds = Math.max(1L, rateLimitProperties.getWindowSeconds());
        long currentEpochSecond = clock.instant().getEpochSecond();
        long windowBucket = currentEpochSecond / windowSeconds;
        long retryAfterSeconds = Math.max(1L, windowSeconds - (currentEpochSecond % windowSeconds));

        String actionKeySegment = action.keySegment();
        String rateLimitKey = redisKeyBuilder.rateLimitWindowKey(actionKeySegment, accountId, windowBucket);
        Duration keyTtl = Duration.ofSeconds(windowSeconds + TTL_SAFETY_BUFFER_SECONDS);

        long requestCount = chatRedisService.incrementAtomic(rateLimitKey, keyTtl);
        if (requestCount < 0L) {
            requestCount = handleRedisUnavailable(actionKeySegment, rateLimitKey, windowBucket, retryAfterSeconds);
        }

        if (requestCount > customLimitPerWindow) {
            if (chatMetrics != null) {
                chatMetrics.incrementRateLimitBlocked(actionKeySegment);
            }
            throw new RateLimitExceededException(buildExceededMessage(action), retryAfterSeconds);
        }
    }

    private long handleRedisUnavailable(
            String actionKeySegment, String rateLimitKey, long windowBucket, long retryAfterSeconds) {
        ChatRateLimitFallbackPolicy fallbackPolicy = rateLimitProperties.getFallbackPolicy() != null
                ? rateLimitProperties.getFallbackPolicy()
                : ChatRateLimitFallbackPolicy.LOCAL_FALLBACK;

        if (chatMetrics != null) {
            chatMetrics.incrementRateLimitFallback(actionKeySegment, fallbackPolicy.name());
        }

        if (fallbackPolicy == ChatRateLimitFallbackPolicy.FAIL_CLOSED) {
            if (chatMetrics != null) {
                chatMetrics.incrementRateLimitBlocked(actionKeySegment);
            }
            log.warn("Redis unavailable during rate limit check for action={}, applying FAIL_CLOSED", actionKeySegment);
            throw new RateLimitExceededException(
                    "Rate limit service is temporarily unavailable. Please retry later.", retryAfterSeconds);
        }

        return incrementLocalFallbackCounter(rateLimitKey, windowBucket);
    }

    private long incrementLocalFallbackCounter(String rateLimitKey, long currentBucket) {
        if (localFallbackCounters.size() >= MAX_FALLBACK_ENTRIES) {
            String activeBucketSuffix = "." + currentBucket;
            localFallbackCounters.keySet().removeIf(existingKey -> !existingKey.endsWith(activeBucketSuffix));
            if (localFallbackCounters.size() >= MAX_FALLBACK_ENTRIES) {
                localFallbackCounters.clear();
            }
        }
        return localFallbackCounters
                .computeIfAbsent(rateLimitKey, ignored -> new AtomicLong(0L))
                .incrementAndGet();
    }

    private static String buildExceededMessage(ChatRateLimitAction action) {
        return switch (action) {
            case MESSAGE_SEND -> "Too many chat messages sent. Please retry later.";
            case ATTACHMENT_UPLOAD -> "Too many attachment upload requests. Please retry later.";
            case CHANNEL_POST_CREATE -> "Too many channel posts created. Please retry later.";
            case INVITE_CREATE, INVITE_REDEEM -> "Too many group invitation link requests. Please retry later.";
        };
    }
}
