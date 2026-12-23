package com.go.go.chat.messaging;

import com.go.go.chat.config.ChatConsumerProperties;
import com.go.go.common.messaging.EventEnvelope;
import com.go.go.common.messaging.MessagingMetrics;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.time.Instant;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.MessagePropertiesBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Coordinates safe at-least-once RabbitMQ delivery handling across all Chat Consumers:
 * idempotency acquisition/rollback, Manual ACK after side effects, bounded exponential-backoff retry,
 * and identifiable DLQ routing with failure headers (AC-02..AC-09, AC-14, AC-16).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.messaging.rabbitmq", name = "enabled", havingValue = "true")
public class ReliableRabbitConsumerSupport {

    public static final String HEADER_RETRY_COUNT = "x-retry-count";
    public static final String HEADER_DLQ_REASON = "x-dlq-reason";
    public static final String HEADER_DLQ_ERROR_CLASS = "x-dlq-error-class";
    public static final String HEADER_DLQ_FAILED_AT = "x-dlq-failed-at";
    public static final String HEADER_DLQ_CONSUMER_GROUP = "x-dlq-consumer-group";
    public static final String HEADER_ORIGINAL_EXCHANGE = "x-original-exchange";
    public static final String HEADER_ORIGINAL_ROUTING_KEY = "x-original-routing-key";
    public static final String HEADER_LAST_ERROR = "x-last-error";

    private static final int MAX_REASON_LENGTH = 500;

    private final IdempotentEventConsumerSupport idempotentConsumerSupport;
    private final RabbitTemplate rabbitTemplate;
    private final ChatConsumerProperties consumerProperties;
    private final MessagingMetrics messagingMetrics;

    public void processWithManualAck(
            String consumerGroup,
            String retryQueueName,
            String deadLetterQueueName,
            EventEnvelope<?> eventEnvelope,
            Message rawAmqpMessage,
            Channel amqpChannel,
            long deliveryTag,
            Runnable businessOperation)
            throws IOException {
        Objects.requireNonNull(businessOperation, "businessOperation must not be null");

        if (eventEnvelope == null || eventEnvelope.eventId() == null || eventEnvelope.eventId().isBlank()) {
            sendToDeadLetterQueue(
                    consumerGroup,
                    deadLetterQueueName,
                    null,
                    rawAmqpMessage,
                    readRetryCount(rawAmqpMessage),
                    "Missing EventEnvelope or eventId",
                    AmqpRejectAndDontRequeueException.class.getSimpleName());
            acknowledgeSafely(amqpChannel, deliveryTag);
            return;
        }

        String eventId = eventEnvelope.eventId().trim();
        String eventType = eventEnvelope.eventType();
        if (!idempotentConsumerSupport.tryAcquireProcessing(consumerGroup, eventEnvelope)) {
            messagingMetrics.incrementConsumerDuplicateSkipped(consumerGroup, eventType);
            log.debug("Skipping duplicate eventId={} for consumerGroup={}", eventId, consumerGroup);
            acknowledgeSafely(amqpChannel, deliveryTag);
            return;
        }

        try {
            businessOperation.run();
            messagingMetrics.incrementConsumerAck(consumerGroup, eventType);
            acknowledgeSafely(amqpChannel, deliveryTag);
        } catch (AmqpRejectAndDontRequeueException permanentError) {
            idempotentConsumerSupport.releaseProcessing(consumerGroup, eventId);
            String reason = summarizeErrorMessage(permanentError);
            sendToDeadLetterQueue(
                    consumerGroup,
                    deadLetterQueueName,
                    eventType,
                    rawAmqpMessage,
                    readRetryCount(rawAmqpMessage),
                    reason,
                    permanentError.getClass().getSimpleName());
            acknowledgeSafely(amqpChannel, deliveryTag);
        } catch (RuntimeException transientError) {
            idempotentConsumerSupport.releaseProcessing(consumerGroup, eventId);
            handleTransientFailure(
                    consumerGroup,
                    retryQueueName,
                    deadLetterQueueName,
                    eventId,
                    eventType,
                    rawAmqpMessage,
                    amqpChannel,
                    deliveryTag,
                    transientError);
        }
    }

    private void handleTransientFailure(
            String consumerGroup,
            String retryQueueName,
            String deadLetterQueueName,
            String eventId,
            String eventType,
            Message rawAmqpMessage,
            Channel amqpChannel,
            long deliveryTag,
            RuntimeException transientError)
            throws IOException {
        int currentRetryCount = readRetryCount(rawAmqpMessage);
        int nextRetryCount = currentRetryCount + 1;
        String errorSummary = summarizeErrorMessage(transientError);

        if (nextRetryCount > Math.max(0, consumerProperties.getMaxRetries())) {
            sendToDeadLetterQueue(
                    consumerGroup,
                    deadLetterQueueName,
                    eventType,
                    rawAmqpMessage,
                    currentRetryCount,
                    errorSummary,
                    transientError.getClass().getSimpleName());
            acknowledgeSafely(amqpChannel, deliveryTag);
            return;
        }

        long retryDelayMs = computeBackoffDelayMs(nextRetryCount);
        MessageProperties originalProperties = rawAmqpMessage.getMessageProperties();
        MessageProperties retryProperties = copyProperties(originalProperties);
        retryProperties.setHeader(HEADER_RETRY_COUNT, nextRetryCount);
        retryProperties.setHeader(HEADER_LAST_ERROR, errorSummary);
        retryProperties.setHeader(HEADER_DLQ_CONSUMER_GROUP, consumerGroup);
        retryProperties.setExpiration(String.valueOf(retryDelayMs));

        preserveOriginalRoutingHeaders(retryProperties, originalProperties);

        Message retryMessage = MessageBuilder.withBody(rawAmqpMessage.getBody())
                .andProperties(retryProperties)
                .build();

        rabbitTemplate.send("", retryQueueName, retryMessage);
        messagingMetrics.incrementConsumerRetry(consumerGroup, eventType);
        log.warn(
                "Scheduled RabbitMQ retry {}/{} in {}ms: consumerGroup={}, eventId={}, eventType={}, error={}",
                nextRetryCount,
                consumerProperties.getMaxRetries(),
                retryDelayMs,
                consumerGroup,
                eventId,
                eventType,
                errorSummary);
        acknowledgeSafely(amqpChannel, deliveryTag);
    }

    private void sendToDeadLetterQueue(
            String consumerGroup,
            String deadLetterQueueName,
            String eventType,
            Message rawAmqpMessage,
            int retryCount,
            String reason,
            String errorClass) {
        MessageProperties originalProperties = rawAmqpMessage != null ? rawAmqpMessage.getMessageProperties() : null;
        MessageProperties dlqProperties = copyProperties(originalProperties);
        dlqProperties.setExpiration(null);
        dlqProperties.setHeader(HEADER_RETRY_COUNT, retryCount);
        dlqProperties.setHeader(HEADER_DLQ_REASON, reason);
        dlqProperties.setHeader(HEADER_DLQ_ERROR_CLASS, errorClass);
        dlqProperties.setHeader(HEADER_DLQ_FAILED_AT, Instant.now().toString());
        dlqProperties.setHeader(HEADER_DLQ_CONSUMER_GROUP, consumerGroup);

        preserveOriginalRoutingHeaders(dlqProperties, originalProperties);

        byte[] body = rawAmqpMessage != null ? rawAmqpMessage.getBody() : new byte[0];
        Message dlqMessage = MessageBuilder.withBody(body)
                .andProperties(dlqProperties)
                .build();

        rabbitTemplate.send(ChatMessagingConventions.CHAT_DEAD_LETTER_EXCHANGE, deadLetterQueueName, dlqMessage);
        messagingMetrics.incrementConsumerDlq(consumerGroup, eventType);
        log.error(
                "Routed RabbitMQ event to DLQ={}: consumerGroup={}, eventType={}, retryCount={}, reason={}",
                deadLetterQueueName,
                consumerGroup,
                eventType,
                retryCount,
                reason);
    }

    private MessageProperties copyProperties(MessageProperties originalProperties) {
        if (originalProperties == null) {
            return MessagePropertiesBuilder.newInstance().build();
        }
        return MessagePropertiesBuilder.fromProperties(originalProperties).build();
    }

    private void preserveOriginalRoutingHeaders(
            MessageProperties targetProperties, MessageProperties originalProperties) {
        if (originalProperties == null) {
            return;
        }
        if (!originalProperties.getHeaders().containsKey(HEADER_ORIGINAL_EXCHANGE)
                && originalProperties.getReceivedExchange() != null) {
            targetProperties.setHeader(HEADER_ORIGINAL_EXCHANGE, originalProperties.getReceivedExchange());
        }
        if (!originalProperties.getHeaders().containsKey(HEADER_ORIGINAL_ROUTING_KEY)
                && originalProperties.getReceivedRoutingKey() != null) {
            targetProperties.setHeader(HEADER_ORIGINAL_ROUTING_KEY, originalProperties.getReceivedRoutingKey());
        }
    }

    private int readRetryCount(Message rawAmqpMessage) {
        if (rawAmqpMessage == null || rawAmqpMessage.getMessageProperties() == null) {
            return 0;
        }
        Object rawHeaderValue = rawAmqpMessage.getMessageProperties().getHeaders().get(HEADER_RETRY_COUNT);
        if (rawHeaderValue instanceof Number numberValue) {
            return Math.max(0, numberValue.intValue());
        }
        if (rawHeaderValue instanceof String textValue) {
            try {
                return Math.max(0, Integer.parseInt(textValue.trim()));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    long computeBackoffDelayMs(int retryAttempt) {
        long baseDelayMs = Math.max(100L, consumerProperties.getInitialRetryDelayMs());
        double multiplier = Math.max(1.0, consumerProperties.getBackoffMultiplier());
        long maxDelayMs = Math.max(baseDelayMs, consumerProperties.getMaxRetryDelayMs());
        double computedDelay = baseDelayMs * Math.pow(multiplier, Math.max(0, retryAttempt - 1));
        if (Double.isInfinite(computedDelay) || computedDelay >= maxDelayMs) {
            return maxDelayMs;
        }
        return Math.max(baseDelayMs, Math.round(computedDelay));
    }

    private String summarizeErrorMessage(Throwable error) {
        String rawMessage = error.getMessage();
        if (rawMessage == null || rawMessage.isBlank()) {
            return error.getClass().getSimpleName();
        }
        String sanitized = rawMessage.replaceAll("(?i)(password|token|secret|authorization)=\\S+", "$1=***").trim();
        return sanitized.length() <= MAX_REASON_LENGTH ? sanitized : sanitized.substring(0, MAX_REASON_LENGTH);
    }

    private void acknowledgeSafely(Channel amqpChannel, long deliveryTag) throws IOException {
        if (amqpChannel != null && amqpChannel.isOpen()) {
            amqpChannel.basicAck(deliveryTag, false);
        }
    }
}
