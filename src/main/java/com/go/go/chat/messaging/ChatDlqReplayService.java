package com.go.go.chat.messaging;

import com.go.go.common.messaging.EventHeaders;
import com.go.go.common.messaging.MessagingMetrics;
import com.rabbitmq.client.GetResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.MessagePropertiesBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.support.DefaultMessagePropertiesConverter;
import org.springframework.amqp.rabbit.support.MessagePropertiesConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Provides controlled, audited DLQ replay back to the originating main queue while preserving
 * {@code eventId} so {@link IdempotentEventConsumerSupport} prevents duplicate side effects (AC-13).
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.messaging.rabbitmq", name = "enabled", havingValue = "true")
public class ChatDlqReplayService {

    public static final String HEADER_REPLAYED_AT = "x-replayed-at";
    public static final String HEADER_REPLAYED_BY = "x-replayed-by";

    private static final int MAX_REPLAY_BATCH = 100;
    private static final Map<String, String> DLQ_TO_MAIN_QUEUE = Map.of(
            ChatMessagingConventions.DLQ_NOTIFICATION_DISPATCH,
            ChatMessagingConventions.QUEUE_NOTIFICATION_DISPATCH,
            ChatMessagingConventions.DLQ_ATTACHMENT_PROCESS,
            ChatMessagingConventions.QUEUE_ATTACHMENT_PROCESS,
            ChatMessagingConventions.DLQ_SEARCH_INDEX,
            ChatMessagingConventions.QUEUE_SEARCH_INDEX);

    private final RabbitTemplate rabbitTemplate;
    private final MessagingMetrics messagingMetrics;
    private final MessagePropertiesConverter propertiesConverter = new DefaultMessagePropertiesConverter();

    public DlqReplayResult replayDeadLetterMessages(
            String deadLetterQueueName, int requestedMaxMessages, boolean resetRetryCount, UUID operatorAccountId) {
        String targetMainQueue = DLQ_TO_MAIN_QUEUE.get(deadLetterQueueName);
        if (targetMainQueue == null) {
            throw new IllegalArgumentException("Unsupported DLQ name: " + deadLetterQueueName);
        }
        int maxMessages = Math.min(MAX_REPLAY_BATCH, Math.max(1, requestedMaxMessages));
        String operatorTag = operatorAccountId != null ? operatorAccountId.toString() : "system";
        List<String> replayedEventIds = new ArrayList<>();

        rabbitTemplate.execute(amqpChannel -> {
            for (int index = 0; index < maxMessages; index++) {
                GetResponse dlqResponse = amqpChannel.basicGet(deadLetterQueueName, false);
                if (dlqResponse == null) {
                    break;
                }
                long deliveryTag = dlqResponse.getEnvelope().getDeliveryTag();
                try {
                    MessageProperties originalProperties = propertiesConverter.toMessageProperties(
                            dlqResponse.getProps(), dlqResponse.getEnvelope(), "UTF-8");
                    Message replayedMessage =
                            buildReplayedMessage(dlqResponse.getBody(), originalProperties, resetRetryCount, operatorTag);
                    rabbitTemplate.send("", targetMainQueue, replayedMessage);
                    amqpChannel.basicAck(deliveryTag, false);

                    messagingMetrics.incrementDlqReplayed(deadLetterQueueName);
                    Object eventIdHeader = originalProperties.getHeaders().get(EventHeaders.EVENT_ID);
                    replayedEventIds.add(eventIdHeader != null ? eventIdHeader.toString() : originalProperties.getMessageId());
                } catch (RuntimeException replayError) {
                    amqpChannel.basicNack(deliveryTag, false, true);
                    throw replayError;
                }
            }
            return null;
        });

        log.info(
                "Audited DLQ replay completed: dlq={}, targetQueue={}, replayedCount={}, resetRetryCount={}, operator={}",
                deadLetterQueueName,
                targetMainQueue,
                replayedEventIds.size(),
                resetRetryCount,
                operatorTag);

        return new DlqReplayResult(
                deadLetterQueueName, targetMainQueue, replayedEventIds.size(), List.copyOf(replayedEventIds));
    }

    private Message buildReplayedMessage(
            byte[] body, MessageProperties originalProperties, boolean resetRetryCount, String operatorTag) {
        Map<String, Object> cleanedHeaders = new LinkedHashMap<>(originalProperties.getHeaders());
        cleanedHeaders.remove(ReliableRabbitConsumerSupport.HEADER_DLQ_REASON);
        cleanedHeaders.remove(ReliableRabbitConsumerSupport.HEADER_DLQ_ERROR_CLASS);
        cleanedHeaders.remove(ReliableRabbitConsumerSupport.HEADER_DLQ_FAILED_AT);
        cleanedHeaders.remove(ReliableRabbitConsumerSupport.HEADER_LAST_ERROR);
        cleanedHeaders.put(HEADER_REPLAYED_AT, Instant.now().toString());
        cleanedHeaders.put(HEADER_REPLAYED_BY, operatorTag);
        if (resetRetryCount) {
            cleanedHeaders.put(ReliableRabbitConsumerSupport.HEADER_RETRY_COUNT, 0);
        }

        MessagePropertiesBuilder propsBuilder = MessagePropertiesBuilder.fromProperties(originalProperties);
        propsBuilder.setExpiration(null);
        cleanedHeaders.forEach(propsBuilder::setHeader);
        MessageProperties updatedProperties = propsBuilder.build();
        updatedProperties.getHeaders().clear();
        updatedProperties.getHeaders().putAll(cleanedHeaders);

        return MessageBuilder.withBody(body).andProperties(updatedProperties).build();
    }

    public record DlqReplayResult(
            String deadLetterQueue, String targetQueue, int replayedCount, List<String> replayedEventIds) {
    }
}
