package com.go.go.chat.messaging;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Monitors RabbitMQ Queue Depth and Consumer Count across all Chat main, retry, and DLQ queues
 * and publishes Micrometer gauges for operational visibility (AC-12).
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.messaging.rabbitmq", name = "enabled", havingValue = "true")
public class ChatRabbitQueueMonitor {

    private static final List<String> MONITORED_QUEUES = List.of(
            ChatMessagingConventions.QUEUE_NOTIFICATION_DISPATCH,
            ChatMessagingConventions.RETRY_QUEUE_NOTIFICATION_DISPATCH,
            ChatMessagingConventions.DLQ_NOTIFICATION_DISPATCH,
            ChatMessagingConventions.QUEUE_ATTACHMENT_PROCESS,
            ChatMessagingConventions.RETRY_QUEUE_ATTACHMENT_PROCESS,
            ChatMessagingConventions.DLQ_ATTACHMENT_PROCESS,
            ChatMessagingConventions.QUEUE_SEARCH_INDEX,
            ChatMessagingConventions.RETRY_QUEUE_SEARCH_INDEX,
            ChatMessagingConventions.DLQ_SEARCH_INDEX);

    private final AmqpAdmin amqpAdmin;
    private final Map<String, AtomicLong> queueDepthGauges = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> consumerCountGauges = new ConcurrentHashMap<>();

    public ChatRabbitQueueMonitor(AmqpAdmin amqpAdmin, MeterRegistry meterRegistry) {
        this.amqpAdmin = amqpAdmin;
        for (String queueName : MONITORED_QUEUES) {
            AtomicLong depthGauge = new AtomicLong(0L);
            AtomicLong consumerGauge = new AtomicLong(0L);
            queueDepthGauges.put(queueName, depthGauge);
            consumerCountGauges.put(queueName, consumerGauge);
            meterRegistry.gauge("go.messaging.queue.depth", Tags.of("queue", queueName), depthGauge);
            meterRegistry.gauge("go.messaging.queue.consumers", Tags.of("queue", queueName), consumerGauge);
        }
    }

    @Scheduled(fixedDelayString = "${app.chat.consumer.monitor-interval-ms:15000}")
    public void refreshMetrics() {
        collectQueueSnapshots();
    }

    public List<QueueSnapshot> collectQueueSnapshots() {
        List<QueueSnapshot> snapshots = new ArrayList<>(MONITORED_QUEUES.size());
        for (String queueName : MONITORED_QUEUES) {
            QueueSnapshot snapshot = inspectSingleQueue(queueName);
            queueDepthGauges.get(queueName).set(Math.max(0L, snapshot.messageCount()));
            consumerCountGauges.get(queueName).set(Math.max(0L, snapshot.consumerCount()));
            snapshots.add(snapshot);
        }
        return snapshots;
    }

    private QueueSnapshot inspectSingleQueue(String queueName) {
        try {
            Properties queueProperties = amqpAdmin.getQueueProperties(queueName);
            if (queueProperties == null) {
                return new QueueSnapshot(queueName, 0L, 0L, false);
            }
            long messageCount = parseLongProperty(queueProperties.get(RabbitAdmin.QUEUE_MESSAGE_COUNT));
            long consumerCount = parseLongProperty(queueProperties.get(RabbitAdmin.QUEUE_CONSUMER_COUNT));
            return new QueueSnapshot(queueName, messageCount, consumerCount, true);
        } catch (RuntimeException brokerError) {
            log.debug("Unable to inspect RabbitMQ queue={}: {}", queueName, brokerError.getMessage());
            return new QueueSnapshot(queueName, -1L, -1L, false);
        }
    }

    private long parseLongProperty(Object rawValue) {
        if (rawValue instanceof Number numberValue) {
            return numberValue.longValue();
        }
        if (rawValue instanceof String textValue) {
            try {
                return Long.parseLong(textValue.trim());
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }
        return 0L;
    }

    public record QueueSnapshot(String queueName, long messageCount, long consumerCount, boolean available) {
    }
}
