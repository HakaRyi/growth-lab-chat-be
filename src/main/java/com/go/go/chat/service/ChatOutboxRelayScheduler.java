package com.go.go.chat.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically relays due {@code PENDING} outbox events to RabbitMQ when both
 * {@code app.chat.outbox.enabled=true} and {@code app.messaging.rabbitmq.enabled=true}.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnExpression(
        "'${app.chat.outbox.enabled:false}' == 'true' and '${app.messaging.rabbitmq.enabled:false}' == 'true'")
public class ChatOutboxRelayScheduler {

    private final ChatOutboxRelayService chatOutboxRelayService;

    @Scheduled(fixedDelayString = "${app.chat.outbox.poll-interval-ms:1000}")
    public void pollAndRelay() {
        chatOutboxRelayService.relayPendingBatch();
    }
}
