package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.chat.config.ChatOutboxProperties;
import com.go.go.chat.entities.ChatOutboxEventDocument;
import com.go.go.chat.enums.ChatOutboxStatus;
import com.go.go.chat.messaging.ChatMessagingConventions;
import com.go.go.chat.repository.ChatOutboxEventRepository;
import com.go.go.common.messaging.EventEnvelope;
import com.go.go.common.messaging.EventPublishException;
import com.go.go.common.messaging.EventPublishOptions;
import com.go.go.common.messaging.EventPublishResult;
import com.go.go.common.messaging.EventPublisher;
import com.go.go.common.messaging.SensitivePayloadException;
import com.go.go.common.messaging.SensitivePayloadGuard;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.ObjectMapper;

class ChatOutboxRelayUnitTest {

    private ChatOutboxEventRepository outboxEventRepository;
    private EventPublisher eventPublisher;
    private ChatOutboxProperties outboxProperties;
    private ChatOutboxRelayService relayService;
    private ChatOutboxService outboxService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        outboxEventRepository = mock(ChatOutboxEventRepository.class);
        eventPublisher = mock(EventPublisher.class);
        outboxProperties = new ChatOutboxProperties();
        outboxProperties.setBatchSize(10);
        outboxProperties.setMaxRetries(3);
        outboxProperties.setInitialBackoffMs(500L);
        outboxProperties.setLeaseDurationMs(30_000L);

        relayService = new ChatOutboxRelayService(outboxEventRepository, eventPublisher, outboxProperties);
        outboxService = new ChatOutboxService(
                outboxEventRepository,
                new SensitivePayloadGuard(new ObjectMapper()),
                outboxProperties,
                mock(ObjectProvider.class));
    }

    @Test
    void relayPendingBatch_publishesAndMarksPublished_preservingEventId() {
        ChatOutboxEventDocument claimed = samplePendingDoc("evt-preserve-1", 0);
        when(outboxEventRepository.claimNextReadyEvent(any(), any()))
                .thenReturn(Optional.of(claimed))
                .thenReturn(Optional.empty());
        when(eventPublisher.publish(
                        eq(ChatMessagingConventions.CHAT_EVENTS_EXCHANGE),
                        eq("chat.channel-post.created"),
                        any(EventEnvelope.class),
                        any(EventPublishOptions.class)))
                .thenReturn(EventPublishResult.acked("evt-preserve-1", ChatMessagingConventions.CHAT_EVENTS_EXCHANGE, "chat.channel-post.created"));

        int publishedCount = relayService.relayPendingBatch();

        assertThat(publishedCount).isEqualTo(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<EventEnvelope<Map<String, Object>>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(eventPublisher)
                .publish(
                        eq(ChatMessagingConventions.CHAT_EVENTS_EXCHANGE),
                        eq("chat.channel-post.created"),
                        envelopeCaptor.capture(),
                        any());
        assertThat(envelopeCaptor.getValue().eventId()).isEqualTo("evt-preserve-1");

        assertThat(claimed.getStatus()).isEqualTo(ChatOutboxStatus.PUBLISHED);
        assertThat(claimed.getPublishedAt()).isNotNull();
        assertThat(claimed.getLeaseExpiresAt()).isNull();
        assertThat(claimed.getLastError()).isNull();
        verify(outboxEventRepository).save(claimed);
    }

    @Test
    void relayPendingBatch_onPublishFailure_schedulesExponentialBackoffRetry() {
        ChatOutboxEventDocument claimed = samplePendingDoc("evt-retry-1", 1);
        when(outboxEventRepository.claimNextReadyEvent(any(), any()))
                .thenReturn(Optional.of(claimed))
                .thenReturn(Optional.empty());
        when(eventPublisher.publish(any(), any(), any(), any()))
                .thenThrow(new EventPublishException("broker unavailable"));

        Instant before = Instant.now();
        int publishedCount = relayService.relayPendingBatch();

        assertThat(publishedCount).isZero();
        assertThat(claimed.getStatus()).isEqualTo(ChatOutboxStatus.PENDING);
        assertThat(claimed.getRetryCount()).isEqualTo(2);
        assertThat(claimed.getLeaseExpiresAt()).isNull();
        assertThat(claimed.getLastError()).contains("broker unavailable");
        // retryCount=2 => backoff = 500ms * 2^(2-1) = 1000ms
        assertThat(claimed.getNextAttemptAt()).isAfterOrEqualTo(before.plusMillis(950L));
    }

    @Test
    void relayPendingBatch_whenMaxRetriesReached_marksFailed() {
        ChatOutboxEventDocument claimed = samplePendingDoc("evt-fail-1", 2);
        when(outboxEventRepository.claimNextReadyEvent(any(), any()))
                .thenReturn(Optional.of(claimed))
                .thenReturn(Optional.empty());
        when(eventPublisher.publish(any(), any(), any(), any()))
                .thenThrow(new EventPublishException("permanent routing error"));

        int publishedCount = relayService.relayPendingBatch();

        assertThat(publishedCount).isZero();
        assertThat(claimed.getStatus()).isEqualTo(ChatOutboxStatus.FAILED);
        assertThat(claimed.getRetryCount()).isEqualTo(3);
        assertThat(claimed.getLeaseExpiresAt()).isNull();
        verify(outboxEventRepository).save(claimed);
    }

    @Test
    void enqueue_rejectsSensitivePayloadBeforeSavingToOutbox() {
        EventEnvelope<Map<String, Object>> unsafe = EventEnvelope.of(
                "chat.channel-post.created",
                "channel-post",
                "post-1",
                Map.of("jwt", "secret-token-value"));

        assertThatThrownBy(() -> outboxService.enqueue(
                        ChatMessagingConventions.CHAT_EVENTS_EXCHANGE,
                        "chat.channel-post.created",
                        unsafe,
                        null))
                .isInstanceOf(SensitivePayloadException.class)
                .hasMessageNotContaining("secret-token-value");

        verify(outboxEventRepository, never()).save(any());
    }

    private static ChatOutboxEventDocument samplePendingDoc(String eventId, int retryCount) {
        Instant now = Instant.now();
        ChatOutboxEventDocument doc = new ChatOutboxEventDocument();
        doc.setId(UUID.randomUUID());
        doc.setEventId(eventId);
        doc.setExchange(ChatMessagingConventions.CHAT_EVENTS_EXCHANGE);
        doc.setRoutingKey("chat.channel-post.created");
        doc.setEventType("chat.channel-post.created");
        doc.setAggregateType("channel-post");
        doc.setAggregateId("post-1");
        doc.setVersion(EventEnvelope.DEFAULT_VERSION);
        doc.setPayload(Map.of("postId", "post-1", "channelId", "ch-1"));
        doc.setOccurredAt(now);
        doc.setStatus(ChatOutboxStatus.PROCESSING);
        doc.setRetryCount(retryCount);
        doc.setNextAttemptAt(now);
        doc.setCreatedAt(now);
        return doc;
    }
}
