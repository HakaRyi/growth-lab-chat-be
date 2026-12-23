package com.go.go.common.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.connection.CorrelationData.Confirm;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import tools.jackson.databind.json.JsonMapper;

class RabbitEventPublisherUnitTest {

    private RabbitTemplate rabbitTemplate;
    private SimpleMeterRegistry meterRegistry;
    private RabbitMessagingProperties messagingProperties;
    private RabbitEventPublisher rabbitEventPublisher;

    @BeforeEach
    void setUp() {
        rabbitTemplate = mock(RabbitTemplate.class);
        meterRegistry = new SimpleMeterRegistry();
        messagingProperties = new RabbitMessagingProperties();
        messagingProperties.setEnabled(true);
        messagingProperties.setPublishConfirmTimeoutMs(200L);

        SensitivePayloadGuard sensitivePayloadGuard =
                new SensitivePayloadGuard(JsonMapper.builder().findAndAddModules().build());
        MessagingMetrics messagingMetrics = new MessagingMetrics(meterRegistry);

        rabbitEventPublisher = new RabbitEventPublisher(
                rabbitTemplate,
                sensitivePayloadGuard,
                messagingMetrics,
                messagingProperties
        );
    }

    @Test
    void publishesWithPersistentHeadersAndReturnsAckedResult() {
        EventEnvelope<Map<String, String>> eventEnvelope = EventEnvelope.of(
                "chat.message.created",
                "message",
                "msg-100",
                Map.of("roomId", "room-9")
        );

        MessageProperties capturedProperties = new MessageProperties();
        doAnswer(invocation -> {
            MessagePostProcessor postProcessor = invocation.getArgument(3);
            postProcessor.postProcessMessage(new Message(new byte[0], capturedProperties));
            CorrelationData correlationData = invocation.getArgument(4);
            correlationData.getFuture().complete(new Confirm(true, null));
            return null;
        }).when(rabbitTemplate).convertAndSend(
                eq("go.chat.events"),
                eq("chat.message.created"),
                eq(eventEnvelope),
                any(MessagePostProcessor.class),
                any(CorrelationData.class)
        );

        EventPublishResult publishResult = rabbitEventPublisher.publish(
                "go.chat.events",
                "chat.message.created",
                eventEnvelope,
                EventPublishOptions.of(EventDeliveryMode.PERSISTENT, "corr-123")
        );

        assertThat(publishResult.acknowledged()).isTrue();
        assertThat(publishResult.eventId()).isEqualTo(eventEnvelope.eventId());
        assertThat(capturedProperties.getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(capturedProperties.getCorrelationId()).isEqualTo("corr-123");
        assertThat(capturedProperties.getHeaders())
                .containsEntry(EventHeaders.EVENT_ID, eventEnvelope.eventId())
                .containsEntry(EventHeaders.EVENT_TYPE, "chat.message.created")
                .containsEntry(EventHeaders.EVENT_VERSION, "1.0")
                .containsEntry(EventHeaders.AGGREGATE_TYPE, "message")
                .containsEntry(EventHeaders.AGGREGATE_ID, "msg-100")
                .containsEntry(EventHeaders.CORRELATION_ID, "corr-123");
        assertThat(meterRegistry.counter("go.messaging.publish.ack", "eventType", "chat.message.created").count())
                .isEqualTo(1.0);
    }

    @Test
    void supportsNonPersistentDeliveryMode() {
        EventEnvelope<Map<String, String>> eventEnvelope = EventEnvelope.of(
                "chat.typing.started",
                "room",
                "room-9",
                Map.of("accountId", "acc-1")
        );

        MessageProperties capturedProperties = new MessageProperties();
        doAnswer(invocation -> {
            MessagePostProcessor postProcessor = invocation.getArgument(3);
            postProcessor.postProcessMessage(new Message(new byte[0], capturedProperties));
            CorrelationData correlationData = invocation.getArgument(4);
            correlationData.getFuture().complete(new Confirm(true, null));
            return null;
        }).when(rabbitTemplate).convertAndSend(
                any(String.class),
                any(String.class),
                any(Object.class),
                any(MessagePostProcessor.class),
                any(CorrelationData.class)
        );

        rabbitEventPublisher.publish(
                "go.chat.events",
                "chat.typing.started",
                eventEnvelope,
                EventPublishOptions.nonPersistent()
        );

        assertThat(capturedProperties.getDeliveryMode()).isEqualTo(MessageDeliveryMode.NON_PERSISTENT);
    }

    @Test
    void throwsEventPublishExceptionAndIncrementsMetricOnBrokerNack() {
        EventEnvelope<Map<String, String>> eventEnvelope = EventEnvelope.of(
                "chat.message.created",
                "message",
                "msg-101",
                Map.of("roomId", "room-9")
        );

        doAnswer(invocation -> {
            CorrelationData correlationData = invocation.getArgument(4);
            correlationData.getFuture().complete(new Confirm(false, "exchange not found"));
            return null;
        }).when(rabbitTemplate).convertAndSend(
                any(String.class),
                any(String.class),
                any(Object.class),
                any(MessagePostProcessor.class),
                any(CorrelationData.class)
        );

        assertThatThrownBy(() -> rabbitEventPublisher.publish("go.chat.events", "chat.message.created", eventEnvelope))
                .isInstanceOf(EventPublishException.class)
                .hasMessageContaining("NACK")
                .hasMessageContaining("exchange not found");

        assertThat(meterRegistry.counter("go.messaging.publish.nack", "eventType", "chat.message.created").count())
                .isEqualTo(1.0);
    }

    @Test
    void throwsEventPublishExceptionAndIncrementsMetricOnConfirmTimeout() {
        EventEnvelope<Map<String, String>> eventEnvelope = EventEnvelope.of(
                "chat.message.created",
                "message",
                "msg-102",
                Map.of("roomId", "room-9")
        );

        doAnswer(invocation -> {
            CorrelationData correlationData = invocation.getArgument(4);
            // Leave future incomplete to trigger configured confirm timeout
            assertThat(correlationData.getFuture()).isInstanceOf(CompletableFuture.class);
            return null;
        }).when(rabbitTemplate).convertAndSend(
                any(String.class),
                any(String.class),
                any(Object.class),
                any(MessagePostProcessor.class),
                any(CorrelationData.class)
        );

        assertThatThrownBy(() -> rabbitEventPublisher.publish("go.chat.events", "chat.message.created", eventEnvelope))
                .isInstanceOf(EventPublishException.class)
                .hasMessageContaining("Timed out");

        assertThat(meterRegistry.counter("go.messaging.publish.timeout", "eventType", "chat.message.created").count())
                .isEqualTo(1.0);
    }

    @Test
    void blocksSensitivePayloadBeforeCallingRabbitTemplate() {
        EventEnvelope<Map<String, String>> sensitiveEnvelope = EventEnvelope.of(
                "chat.message.created",
                "message",
                "msg-103",
                Map.of("refreshToken", "secret-token-value")
        );

        assertThatThrownBy(() -> rabbitEventPublisher.publish(
                "go.chat.events", "chat.message.created", sensitiveEnvelope))
                .isInstanceOf(SensitivePayloadException.class)
                .hasMessageNotContaining("secret-token-value");

        verifyNoInteractions(rabbitTemplate);
        assertThat(meterRegistry.counter(
                "go.messaging.publish.rejected_sensitive", "eventType", "chat.message.created").count())
                .isEqualTo(1.0);
    }
}
