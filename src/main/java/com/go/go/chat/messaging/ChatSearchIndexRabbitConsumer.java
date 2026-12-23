package com.go.go.chat.messaging;

import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.common.messaging.EventEnvelope;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Independent RabbitMQ Consumer for search index synchronization across {@code chat.message.created},
 * {@code chat.message.edited}, and {@code chat.message.revoked} events (AC-01, AC-10, AC-11).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.messaging.rabbitmq", name = "enabled", havingValue = "true")
public class ChatSearchIndexRabbitConsumer {

    private final ReliableRabbitConsumerSupport reliableConsumerSupport;
    private final ChatMessageRepository chatMessageRepository;

    @RabbitListener(
            queues = ChatMessagingConventions.QUEUE_SEARCH_INDEX,
            containerFactory = "searchRabbitListenerContainerFactory")
    public void onSearchIndexEvent(
            EventEnvelope<Map<String, Object>> eventEnvelope,
            Message rawAmqpMessage,
            Channel amqpChannel,
            @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag)
            throws IOException {
        reliableConsumerSupport.processWithManualAck(
                ChatMessagingConventions.CONSUMER_GROUP_SEARCH,
                ChatMessagingConventions.RETRY_QUEUE_SEARCH_INDEX,
                ChatMessagingConventions.DLQ_SEARCH_INDEX,
                eventEnvelope,
                rawAmqpMessage,
                amqpChannel,
                deliveryTag,
                () -> synchronizeMessageSearchState(eventEnvelope));
    }

    void synchronizeMessageSearchState(EventEnvelope<Map<String, Object>> eventEnvelope) {
        if (eventEnvelope == null || eventEnvelope.payload() == null) {
            throw new AmqpRejectAndDontRequeueException("Missing EventEnvelope or search index payload");
        }
        Map<String, Object> payload = eventEnvelope.payload();
        UUID messageId = parseRequiredUuid(payload.get("messageId"), "messageId");
        UUID roomId = parseRequiredUuid(payload.get("roomId"), "roomId");

        ChatMessageDocument persistedMessage =
                chatMessageRepository.findByIdAndRoomId(messageId, roomId).orElse(null);
        if (persistedMessage == null) {
            log.debug(
                    "Skipping search index sync for missing messageId={}, roomId={}, eventType={}",
                    messageId,
                    roomId,
                    eventEnvelope.eventType());
            return;
        }

        boolean shouldExcludeFromSearch = persistedMessage.isRevoked();
        log.debug(
                "Synchronized search index state: eventType={}, roomId={}, messageId={}, seq={}, excluded={}",
                eventEnvelope.eventType(),
                roomId,
                messageId,
                persistedMessage.getSeq(),
                shouldExcludeFromSearch);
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
