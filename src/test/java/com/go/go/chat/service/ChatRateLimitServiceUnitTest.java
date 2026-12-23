package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.config.ChatRateLimitProperties;
import com.go.go.chat.config.ChatRedisProperties;
import com.go.go.chat.enums.ChatRateLimitAction;
import com.go.go.chat.enums.ChatRateLimitFallbackPolicy;
import com.go.go.exception.RateLimitExceededException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ChatRateLimitServiceImpl} covering atomic limits, metrics, and fallback policies. */
class ChatRateLimitServiceUnitTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-16T09:00:15Z");

    private ChatRedisService chatRedisService;
    private ChatRedisKeyBuilder redisKeyBuilder;
    private ChatRateLimitProperties rateLimitProperties;
    private SimpleMeterRegistry meterRegistry;
    private ChatMetrics chatMetrics;
    private ChatRateLimitServiceImpl rateLimitService;

    @BeforeEach
    void setUp() {
        chatRedisService = mock(ChatRedisService.class);
        ChatRedisProperties redisProperties = new ChatRedisProperties();
        redisProperties.setKeyPrefix("go:chat");
        redisKeyBuilder = new ChatRedisKeyBuilder(redisProperties);

        rateLimitProperties = new ChatRateLimitProperties();
        rateLimitProperties.setEnabled(true);
        rateLimitProperties.setWindowSeconds(60L);
        rateLimitProperties.setFallbackPolicy(ChatRateLimitFallbackPolicy.LOCAL_FALLBACK);
        rateLimitProperties.setMessageSendPerMinute(3);
        rateLimitProperties.setAttachmentUploadPerMinute(2);

        meterRegistry = new SimpleMeterRegistry();
        chatMetrics = new ChatMetrics(meterRegistry);
        Clock fixedClock = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

        rateLimitService = new ChatRateLimitServiceImpl(
                chatRedisService, redisKeyBuilder, rateLimitProperties, chatMetrics, fixedClock);
    }

    @Test
    void allowsRequestsWithinLimitAndRejectsWhenExceededWithMetricsAndRetryAfter() {
        UUID accountId = UUID.randomUUID();
        long expectedBucket = FIXED_INSTANT.getEpochSecond() / 60L;
        String expectedKey = redisKeyBuilder.rateLimitWindowKey("message-send", accountId, expectedBucket);
        Duration expectedTtl = Duration.ofSeconds(65L);

        when(chatRedisService.incrementAtomic(expectedKey, expectedTtl)).thenReturn(1L, 2L, 3L, 4L);

        rateLimitService.enforceLimit(ChatRateLimitAction.MESSAGE_SEND, accountId);
        rateLimitService.enforceLimit(ChatRateLimitAction.MESSAGE_SEND, accountId);
        rateLimitService.enforceLimit(ChatRateLimitAction.MESSAGE_SEND, accountId);

        assertThatThrownBy(() -> rateLimitService.enforceLimit(ChatRateLimitAction.MESSAGE_SEND, accountId))
                .isInstanceOf(RateLimitExceededException.class)
                .satisfies(thrown -> {
                    RateLimitExceededException rateLimitException = (RateLimitExceededException) thrown;
                    assertThat(rateLimitException.getRetryAfterSeconds()).isEqualTo(45L);
                });

        assertThat(meterRegistry.counter("chat.rate_limit.blocked", "action", "message-send").count())
                .isEqualTo(1.0);
        verify(chatRedisService, org.mockito.Mockito.times(4)).incrementAtomic(expectedKey, expectedTtl);
    }

    @Test
    void separatesKeysByActionAndAccount() {
        UUID firstAccountId = UUID.randomUUID();
        UUID secondAccountId = UUID.randomUUID();
        long expectedBucket = FIXED_INSTANT.getEpochSecond() / 60L;
        String messageKey = redisKeyBuilder.rateLimitWindowKey("message-send", firstAccountId, expectedBucket);
        String uploadKey = redisKeyBuilder.rateLimitWindowKey("attachment-upload", firstAccountId, expectedBucket);
        String secondAccountUploadKey =
                redisKeyBuilder.rateLimitWindowKey("attachment-upload", secondAccountId, expectedBucket);

        when(chatRedisService.incrementAtomic(eq(messageKey), any())).thenReturn(1L);
        when(chatRedisService.incrementAtomic(eq(uploadKey), any())).thenReturn(1L);
        when(chatRedisService.incrementAtomic(eq(secondAccountUploadKey), any())).thenReturn(1L);

        rateLimitService.enforceLimit(ChatRateLimitAction.MESSAGE_SEND, firstAccountId);
        rateLimitService.enforceLimit(ChatRateLimitAction.ATTACHMENT_UPLOAD, firstAccountId);
        rateLimitService.enforceLimit(ChatRateLimitAction.ATTACHMENT_UPLOAD, secondAccountId);

        verify(chatRedisService).incrementAtomic(eq(messageKey), any());
        verify(chatRedisService).incrementAtomic(eq(uploadKey), any());
        verify(chatRedisService).incrementAtomic(eq(secondAccountUploadKey), any());
    }

    @Test
    void localFallbackStillProtectsApiWhenRedisIsUnavailable() {
        UUID accountId = UUID.randomUUID();
        when(chatRedisService.incrementAtomic(any(), any())).thenReturn(-1L);

        rateLimitService.enforceLimit(ChatRateLimitAction.ATTACHMENT_UPLOAD, accountId);
        rateLimitService.enforceLimit(ChatRateLimitAction.ATTACHMENT_UPLOAD, accountId);

        assertThatThrownBy(() -> rateLimitService.enforceLimit(ChatRateLimitAction.ATTACHMENT_UPLOAD, accountId))
                .isInstanceOf(RateLimitExceededException.class);

        assertThat(meterRegistry
                        .counter("chat.rate_limit.fallback", "action", "attachment-upload", "policy", "LOCAL_FALLBACK")
                        .count())
                .isEqualTo(3.0);
        assertThat(meterRegistry
                        .counter("chat.rate_limit.blocked", "action", "attachment-upload")
                        .count())
                .isEqualTo(1.0);
    }

    @Test
    void failClosedRejectsImmediatelyWhenRedisIsUnavailable() {
        UUID accountId = UUID.randomUUID();
        rateLimitProperties.setFallbackPolicy(ChatRateLimitFallbackPolicy.FAIL_CLOSED);
        when(chatRedisService.incrementAtomic(any(), any())).thenReturn(-1L);

        assertThatThrownBy(() -> rateLimitService.enforceLimit(ChatRateLimitAction.CHANNEL_POST_CREATE, accountId))
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessageContaining("temporarily unavailable");

        assertThat(meterRegistry
                        .counter("chat.rate_limit.fallback", "action", "channel-post-create", "policy", "FAIL_CLOSED")
                        .count())
                .isEqualTo(1.0);
        assertThat(meterRegistry
                        .counter("chat.rate_limit.blocked", "action", "channel-post-create")
                        .count())
                .isEqualTo(1.0);
    }

    @Test
    void skipsEnforcementWhenDisabled() {
        rateLimitProperties.setEnabled(false);

        rateLimitService.enforceLimit(ChatRateLimitAction.MESSAGE_SEND, UUID.randomUUID());

        verifyNoInteractions(chatRedisService);
    }
}
