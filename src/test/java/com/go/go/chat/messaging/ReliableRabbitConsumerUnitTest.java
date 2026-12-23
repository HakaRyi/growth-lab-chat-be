package com.go.go.chat.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.chat.config.ChatConsumerProperties;
import com.go.go.common.messaging.EventEnvelope;
import com.go.go.common.messaging.MessagingMetrics;
import com.rabbitmq.client.Channel;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessagePropertiesBuilder;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class ReliableRabbitConsumerUnitTest {

    private IdempotentEventConsumerSupport idempotentConsumerSupport;
    private RabbitTemplate rabbitTemplate;
    private ChatConsumerProperties consumerProperties;
    private MessagingMetrics messagingMetrics;
    private SimpleMeterRegistry meterRegistry;
    private ReliableRabbitConsumerSupport reliableConsumerSupport;

    @BeforeEach
    void setUp() {
        idempotentConsumerSupport = mock(IdempotentEventConsumerSupport.class);
        rabbitTemplate = mock(RabbitTemplate.class);
        consumerProperties = new ChatConsumerProperties();
        consumerProperties.setMaxRetries(3);
        consumerProperties.setInitialRetryDelayMs(2000L);
        consumerProperties.setBackoffMultiplier(2.0);
        consumerProperties.setMaxRetryDelayMs(10000L);

        meterRegistry = new SimpleMeterRegistry();
        messagingMetrics = new MessagingMetrics(meterRegistry);
        reliableConsumerSupport = new ReliableRabbitConsumerSupport(
                idempotentConsumerSupport, rabbitTemplate, consumerProperties, messagingMetrics);
    }

    @Test
    void processWithManualAck_acksOnlyAfterBusinessOperationCompletes() throws Exception {
        EventEnvelope<Map<String, Object>> eventEnvelope =
                EventEnvelope.of(ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED, "message", "msg-1", Map.of());
        Message rawAmqpMessage = buildAmqpMessage(0);
        Channel amqpChannel = mock(Channel.class);
        when(amqpChannel.isOpen()).thenReturn(true);
        when(idempotentConsumerSupport.tryAcquireProcessing("notification", eventEnvelope)).thenReturn(true);

        AtomicBoolean businessExecuted = new AtomicBoolean(false);
        reliableConsumerSupport.processWithManualAck(
                "notification",
                ChatMessagingConventions.RETRY_QUEUE_NOTIFICATION_DISPATCH,
                ChatMessagingConventions.DLQ_NOTIFICATION_DISPATCH,
                eventEnvelope,
                rawAmqpMessage,
                amqpChannel,
                42L,
                () -> businessExecuted.set(true));

        assertThat(businessExecuted.get()).isTrue();
        verify(amqpChannel).basicAck(42L, false);
        verify(idempotentConsumerSupport, never()).releaseProcessing(any(), any());
        assertThat(meterRegistry.get("go.messaging.consumer.ack").counter().count()).isEqualTo(1.0);
    }

    @Test
    void processWithManualAck_whenDuplicateEvent_skipsSideEffectAndAcks() throws Exception {
        EventEnvelope<Map<String, Object>> eventEnvelope =
                EventEnvelope.of(ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED, "message", "msg-dup", Map.of());
        Message rawAmqpMessage = buildAmqpMessage(0);
        Channel amqpChannel = mock(Channel.class);
        when(amqpChannel.isOpen()).thenReturn(true);
        when(idempotentConsumerSupport.tryAcquireProcessing("search", eventEnvelope)).thenReturn(false);

        AtomicBoolean businessExecuted = new AtomicBoolean(false);
        reliableConsumerSupport.processWithManualAck(
                "search",
                ChatMessagingConventions.RETRY_QUEUE_SEARCH_INDEX,
                ChatMessagingConventions.DLQ_SEARCH_INDEX,
                eventEnvelope,
                rawAmqpMessage,
                amqpChannel,
                7L,
                () -> businessExecuted.set(true));

        assertThat(businessExecuted.get()).isFalse();
        verify(amqpChannel).basicAck(7L, false);
        verify(rabbitTemplate, never()).send(any(), any(), any(Message.class));
        assertThat(meterRegistry.get("go.messaging.consumer.duplicate_skipped").counter().count()).isEqualTo(1.0);
    }

    @Test
    void processWithManualAck_whenTransientFailureBelowMaxRetries_releasesIdempotencyAndPublishesToRetryQueue()
            throws Exception {
        EventEnvelope<Map<String, Object>> eventEnvelope =
                EventEnvelope.of(ChatMessagingConventions.ROUTING_KEY_MESSAGE_EDITED, "message", "msg-2", Map.of());
        Message rawAmqpMessage = buildAmqpMessage(1);
        Channel amqpChannel = mock(Channel.class);
        when(amqpChannel.isOpen()).thenReturn(true);
        when(idempotentConsumerSupport.tryAcquireProcessing("search", eventEnvelope)).thenReturn(true);

        Runnable failingOperation = mock(Runnable.class);
        doThrow(new IllegalStateException("Temporary DB timeout")).when(failingOperation).run();

        reliableConsumerSupport.processWithManualAck(
                "search",
                ChatMessagingConventions.RETRY_QUEUE_SEARCH_INDEX,
                ChatMessagingConventions.DLQ_SEARCH_INDEX,
                eventEnvelope,
                rawAmqpMessage,
                amqpChannel,
                11L,
                failingOperation);

        verify(idempotentConsumerSupport).releaseProcessing("search", eventEnvelope.eventId());

        ArgumentCaptor<Message> retryMessageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(rabbitTemplate)
                .send(eq(""), eq(ChatMessagingConventions.RETRY_QUEUE_SEARCH_INDEX), retryMessageCaptor.capture());

        Message publishedRetryMessage = retryMessageCaptor.getValue();
        assertThat(publishedRetryMessage.getMessageProperties().getHeaders())
                .containsEntry(ReliableRabbitConsumerSupport.HEADER_RETRY_COUNT, 2)
                .containsEntry(ReliableRabbitConsumerSupport.HEADER_LAST_ERROR, "Temporary DB timeout");
        assertThat(publishedRetryMessage.getMessageProperties().getExpiration()).isEqualTo("4000");
        verify(amqpChannel).basicAck(11L, false);
    }

    @Test
    void processWithManualAck_whenRetriesExhausted_routesToDlqWithSanitizedReason() throws Exception {
        EventEnvelope<Map<String, Object>> eventEnvelope =
                EventEnvelope.of(ChatMessagingConventions.ROUTING_KEY_MESSAGE_REVOKED, "message", "msg-3", Map.of());
        Message rawAmqpMessage = buildAmqpMessage(3);
        Channel amqpChannel = mock(Channel.class);
        when(amqpChannel.isOpen()).thenReturn(true);
        when(idempotentConsumerSupport.tryAcquireProcessing("attachment", eventEnvelope)).thenReturn(true);

        reliableConsumerSupport.processWithManualAck(
                "attachment",
                ChatMessagingConventions.RETRY_QUEUE_ATTACHMENT_PROCESS,
                ChatMessagingConventions.DLQ_ATTACHMENT_PROCESS,
                eventEnvelope,
                rawAmqpMessage,
                amqpChannel,
                99L,
                () -> {
                    throw new IllegalStateException("S3 down password=supersecret token=abc123");
                });

        verify(idempotentConsumerSupport).releaseProcessing("attachment", eventEnvelope.eventId());

        ArgumentCaptor<Message> dlqMessageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(rabbitTemplate).send(
                eq(ChatMessagingConventions.CHAT_DEAD_LETTER_EXCHANGE),
                eq(ChatMessagingConventions.DLQ_ATTACHMENT_PROCESS),
                dlqMessageCaptor.capture());

        Map<String, Object> dlqHeaders = dlqMessageCaptor.getValue().getMessageProperties().getHeaders();
        assertThat(dlqHeaders)
                .containsEntry(ReliableRabbitConsumerSupport.HEADER_RETRY_COUNT, 3)
                .containsEntry(ReliableRabbitConsumerSupport.HEADER_DLQ_CONSUMER_GROUP, "attachment")
                .containsEntry(ReliableRabbitConsumerSupport.HEADER_DLQ_ERROR_CLASS, "IllegalStateException")
                .containsKey(ReliableRabbitConsumerSupport.HEADER_DLQ_FAILED_AT);
        assertThat(dlqHeaders.get(ReliableRabbitConsumerSupport.HEADER_DLQ_REASON).toString())
                .contains("password=***")
                .contains("token=***")
                .doesNotContain("supersecret")
                .doesNotContain("abc123");
        verify(amqpChannel).basicAck(99L, false);
    }

    @Test
    void processWithManualAck_whenPermanentRejection_routesImmediatelyToDlq() throws Exception {
        EventEnvelope<Map<String, Object>> eventEnvelope =
                EventEnvelope.of(ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED, "message", "msg-4", Map.of());
        Message rawAmqpMessage = buildAmqpMessage(0);
        Channel amqpChannel = mock(Channel.class);
        when(amqpChannel.isOpen()).thenReturn(true);
        when(idempotentConsumerSupport.tryAcquireProcessing("notification", eventEnvelope)).thenReturn(true);

        reliableConsumerSupport.processWithManualAck(
                "notification",
                ChatMessagingConventions.RETRY_QUEUE_NOTIFICATION_DISPATCH,
                ChatMessagingConventions.DLQ_NOTIFICATION_DISPATCH,
                eventEnvelope,
                rawAmqpMessage,
                amqpChannel,
                55L,
                () -> {
                    throw new AmqpRejectAndDontRequeueException("Malformed payload");
                });

        verify(idempotentConsumerSupport).releaseProcessing("notification", eventEnvelope.eventId());
        verify(rabbitTemplate).send(
                eq(ChatMessagingConventions.CHAT_DEAD_LETTER_EXCHANGE),
                eq(ChatMessagingConventions.DLQ_NOTIFICATION_DISPATCH),
                any(Message.class));
        verify(amqpChannel).basicAck(55L, false);
    }

    @Test
    void queueMonitor_recordsDepthAndConsumerCountGauges() {
        AmqpAdmin amqpAdmin = mock(AmqpAdmin.class);
        Properties queueProps = new Properties();
        queueProps.put(RabbitAdmin.QUEUE_MESSAGE_COUNT, 14);
        queueProps.put(RabbitAdmin.QUEUE_CONSUMER_COUNT, 2);
        when(amqpAdmin.getQueueProperties(ChatMessagingConventions.QUEUE_NOTIFICATION_DISPATCH)).thenReturn(queueProps);

        ChatRabbitQueueMonitor queueMonitor = new ChatRabbitQueueMonitor(amqpAdmin, meterRegistry);
        var snapshots = queueMonitor.collectQueueSnapshots();

        assertThat(snapshots).hasSize(9);
        assertThat(meterRegistry
                        .get("go.messaging.queue.depth")
                        .tag("queue", ChatMessagingConventions.QUEUE_NOTIFICATION_DISPATCH)
                        .gauge()
                        .value())
                .isEqualTo(14.0);
        assertThat(meterRegistry
                        .get("go.messaging.queue.consumers")
                        .tag("queue", ChatMessagingConventions.QUEUE_NOTIFICATION_DISPATCH)
                        .gauge()
                        .value())
                .isEqualTo(2.0);
    }

    private Message buildAmqpMessage(int retryCount) {
        return MessageBuilder.withBody("{}".getBytes(StandardCharsets.UTF_8))
                .andProperties(MessagePropertiesBuilder.newInstance()
                        .setMessageId(UUID.randomUUID().toString())
                        .setHeader(ReliableRabbitConsumerSupport.HEADER_RETRY_COUNT, retryCount)
                        .build())
                .build();
    }
}
