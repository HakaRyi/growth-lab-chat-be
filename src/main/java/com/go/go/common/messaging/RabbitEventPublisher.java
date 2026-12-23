package com.go.go.common.messaging;

import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.connection.CorrelationData.Confirm;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

/**
 * Central RabbitMQ publisher that enforces payload safety, applies standardized AMQP headers
 * and delivery modes, and awaits correlated publisher confirmation.
 */
@Slf4j
@RequiredArgsConstructor
public class RabbitEventPublisher implements EventPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final SensitivePayloadGuard sensitivePayloadGuard;
    private final MessagingMetrics messagingMetrics;
    private final RabbitMessagingProperties messagingProperties;

    @Override
    public EventPublishResult publish(
            String exchange,
            String routingKey,
            EventEnvelope<?> eventEnvelope,
            EventPublishOptions publishOptions
    ) {
        String targetExchange = requireNonBlank(exchange, "exchange");
        String targetRoutingKey = requireNonBlank(routingKey, "routingKey");
        Objects.requireNonNull(eventEnvelope, "eventEnvelope must not be null");
        EventPublishOptions resolvedOptions = publishOptions == null
                ? EventPublishOptions.persistent()
                : publishOptions;

        try {
            sensitivePayloadGuard.assertSafe(eventEnvelope.eventType(), eventEnvelope.payload());
        } catch (SensitivePayloadException sensitiveEx) {
            messagingMetrics.incrementSensitivePayloadRejected(eventEnvelope.eventType());
            throw sensitiveEx;
        }

        CorrelationData correlationData = new CorrelationData(eventEnvelope.eventId());
        MessagePostProcessor metadataPostProcessor = buildMetadataPostProcessor(eventEnvelope, resolvedOptions);

        rabbitTemplate.convertAndSend(
                targetExchange,
                targetRoutingKey,
                eventEnvelope,
                metadataPostProcessor,
                correlationData
        );

        return awaitPublisherConfirm(targetExchange, targetRoutingKey, eventEnvelope, correlationData);
    }

    private MessagePostProcessor buildMetadataPostProcessor(
            EventEnvelope<?> eventEnvelope,
            EventPublishOptions publishOptions
    ) {
        return amqpMessage -> {
            MessageProperties messageProperties = amqpMessage.getMessageProperties();
            messageProperties.setDeliveryMode(publishOptions.deliveryMode().toAmqpDeliveryMode());
            messageProperties.setMessageId(eventEnvelope.eventId());
            messageProperties.setCorrelationId(publishOptions.correlationId());
            messageProperties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
            messageProperties.setType(eventEnvelope.eventType());
            messageProperties.setHeader(EventHeaders.EVENT_ID, eventEnvelope.eventId());
            messageProperties.setHeader(EventHeaders.EVENT_TYPE, eventEnvelope.eventType());
            messageProperties.setHeader(EventHeaders.EVENT_VERSION, eventEnvelope.version());
            messageProperties.setHeader(EventHeaders.AGGREGATE_TYPE, eventEnvelope.aggregateType());
            messageProperties.setHeader(EventHeaders.AGGREGATE_ID, eventEnvelope.aggregateId());
            messageProperties.setHeader(EventHeaders.CORRELATION_ID, publishOptions.correlationId());
            return amqpMessage;
        };
    }

    private EventPublishResult awaitPublisherConfirm(
            String exchange,
            String routingKey,
            EventEnvelope<?> eventEnvelope,
            CorrelationData correlationData
    ) {
        long confirmTimeoutMs = messagingProperties.getPublishConfirmTimeoutMs();
        try {
            Confirm brokerConfirm = correlationData.getFuture().get(confirmTimeoutMs, TimeUnit.MILLISECONDS);
            if (brokerConfirm != null && brokerConfirm.ack()) {
                messagingMetrics.incrementPublishAck(eventEnvelope.eventType());
                return EventPublishResult.acked(eventEnvelope.eventId(), exchange, routingKey);
            }
            String brokerReason = brokerConfirm == null ? "missing broker confirm" : brokerConfirm.reason();
            messagingMetrics.incrementPublishNack(eventEnvelope.eventType());
            throw new EventPublishException(
                    "RabbitMQ NACK for eventId=" + eventEnvelope.eventId()
                            + ", eventType=" + eventEnvelope.eventType()
                            + ", exchange=" + exchange
                            + ", routingKey=" + routingKey
                            + ", reason=" + brokerReason);
        } catch (TimeoutException timeoutEx) {
            messagingMetrics.incrementPublishTimeout(eventEnvelope.eventType());
            throw new EventPublishException(
                    "Timed out after " + confirmTimeoutMs + "ms waiting for RabbitMQ confirm for eventId="
                            + eventEnvelope.eventId() + ", eventType=" + eventEnvelope.eventType(),
                    timeoutEx);
        } catch (InterruptedException interruptedEx) {
            Thread.currentThread().interrupt();
            throw new EventPublishException(
                    "Interrupted while waiting for RabbitMQ confirm for eventId=" + eventEnvelope.eventId(),
                    interruptedEx);
        } catch (ExecutionException executionEx) {
            messagingMetrics.incrementPublishNack(eventEnvelope.eventType());
            throw new EventPublishException(
                    "Failed while waiting for RabbitMQ confirm for eventId=" + eventEnvelope.eventId(),
                    executionEx.getCause());
        }
    }

    private String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value.trim();
    }
}
