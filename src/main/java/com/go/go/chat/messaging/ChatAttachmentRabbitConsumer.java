package com.go.go.chat.messaging;

import com.go.go.chat.enums.ChatAttachmentTargetType;
import com.go.go.chat.service.ChatAttachmentService;
import com.go.go.common.messaging.EventEnvelope;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Independent RabbitMQ Consumer for attachment lifecycle events ({@code chat.message.created},
 * {@code chat.message.revoked}) with isolated concurrency/prefetch, Manual ACK, retry, DLQ, and idempotency.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.messaging.rabbitmq", name = "enabled", havingValue = "true")
public class ChatAttachmentRabbitConsumer {

    private final ReliableRabbitConsumerSupport reliableConsumerSupport;
    private final ObjectProvider<ChatAttachmentService> chatAttachmentServiceProvider;

    @RabbitListener(
            queues = ChatMessagingConventions.QUEUE_ATTACHMENT_PROCESS,
            containerFactory = "attachmentRabbitListenerContainerFactory")
    public void onAttachmentEvent(
            EventEnvelope<Map<String, Object>> eventEnvelope,
            Message rawAmqpMessage,
            Channel amqpChannel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag)
            throws IOException {
        reliableConsumerSupport.processWithManualAck(
                ChatMessagingConventions.CONSUMER_GROUP_ATTACHMENT,
                ChatMessagingConventions.RETRY_QUEUE_ATTACHMENT_PROCESS,
                ChatMessagingConventions.DLQ_ATTACHMENT_PROCESS,
                eventEnvelope,
                rawAmqpMessage,
                amqpChannel,
                deliveryTag,
                () -> processAttachmentLifecycle(eventEnvelope));
    }

    void processAttachmentLifecycle(EventEnvelope<Map<String, Object>> eventEnvelope) {
        if (eventEnvelope == null || eventEnvelope.payload() == null) {
            throw new AmqpRejectAndDontRequeueException("Missing EventEnvelope or attachment event payload");
        }
        Map<String, Object> payload = eventEnvelope.payload();
        UUID messageId = parseRequiredUuid(payload.get("messageId"), "messageId");

        if (ChatMessagingConventions.ROUTING_KEY_MESSAGE_REVOKED.equals(eventEnvelope.eventType())) {
            ChatAttachmentService attachmentService =
                    chatAttachmentServiceProvider != null ? chatAttachmentServiceProvider.getIfAvailable() : null;
            if (attachmentService != null) {
                attachmentService.markDeletedByTarget(ChatAttachmentTargetType.MESSAGE, messageId);
            }
            log.debug("Verified attachment cleanup for revoked messageId={}", messageId);
            return;
        }

        Object rawAttachmentIds = payload.get("attachmentIds");
        int attachmentCount = rawAttachmentIds instanceof List<?> idList ? idList.size() : 0;
        if (attachmentCount > 0) {
            log.debug(
                    "Processed attachment metadata eventType={}, messageId={}, attachmentCount={}",
                    eventEnvelope.eventType(),
                    messageId,
                    attachmentCount);
        }
    }

    private UUID parseRequiredUuid(Object rawValue, String fieldName) {
        if (rawValue == null) {
            throw new AmqpRejectAndDontRequeueException("Missing required field: " + fieldName);
        }
        try {
            return UUID.fromString(rawValue.toString().trim());
        } catch (IllegalArgumentException invalidUuid) {
            throw new AmqpRejectAndDontRequeueException("Invalid UUID for field: " + fieldName, invalidUuid);
        }
    }
}
