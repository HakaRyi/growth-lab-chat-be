package com.go.go.chat.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Version-controlled declaration of the shared Chat Topic Exchange, Dead-Letter Exchange,
 * and independent Consumer queues, retry queues, and DLQs for notification, attachment, and search.
 */
@Configuration
@ConditionalOnProperty(prefix = "app.messaging.rabbitmq", name = "enabled", havingValue = "true")
public class ChatRabbitTopologyConfig {

    @Bean
    public TopicExchange chatEventsExchange() {
        return ExchangeBuilder
                .topicExchange(ChatMessagingConventions.CHAT_EVENTS_EXCHANGE)
                .durable(true)
                .build();
    }

    @Bean
    public TopicExchange chatDeadLetterExchange() {
        return ExchangeBuilder
                .topicExchange(ChatMessagingConventions.CHAT_DEAD_LETTER_EXCHANGE)
                .durable(true)
                .build();
    }

    // --- 1. Notification Consumer Topology ---

    @Bean
    public Queue chatNotificationDispatchQueue() {
        return buildDurableMainQueue(
                ChatMessagingConventions.QUEUE_NOTIFICATION_DISPATCH,
                ChatMessagingConventions.DLQ_NOTIFICATION_DISPATCH);
    }

    @Bean
    public Queue chatNotificationDispatchRetryQueue() {
        return buildDurableRetryQueue(
                ChatMessagingConventions.RETRY_QUEUE_NOTIFICATION_DISPATCH,
                ChatMessagingConventions.QUEUE_NOTIFICATION_DISPATCH);
    }

    @Bean
    public Queue chatNotificationDispatchDeadLetterQueue() {
        return QueueBuilder.durable(ChatMessagingConventions.DLQ_NOTIFICATION_DISPATCH).build();
    }

    @Bean
    public Binding chatNotificationMessageCreatedBinding(
            Queue chatNotificationDispatchQueue, TopicExchange chatEventsExchange) {
        return BindingBuilder.bind(chatNotificationDispatchQueue)
                .to(chatEventsExchange)
                .with(ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED);
    }

    @Bean
    public Binding chatNotificationMessageEditedBinding(
            Queue chatNotificationDispatchQueue, TopicExchange chatEventsExchange) {
        return BindingBuilder.bind(chatNotificationDispatchQueue)
                .to(chatEventsExchange)
                .with(ChatMessagingConventions.ROUTING_KEY_MESSAGE_EDITED);
    }

    @Bean
    public Binding chatNotificationDispatchDeadLetterBinding(
            Queue chatNotificationDispatchDeadLetterQueue, TopicExchange chatDeadLetterExchange) {
        return BindingBuilder.bind(chatNotificationDispatchDeadLetterQueue)
                .to(chatDeadLetterExchange)
                .with(ChatMessagingConventions.DLQ_NOTIFICATION_DISPATCH);
    }

    // --- 2. Attachment Consumer Topology ---

    @Bean
    public Queue chatAttachmentProcessQueue() {
        return buildDurableMainQueue(
                ChatMessagingConventions.QUEUE_ATTACHMENT_PROCESS,
                ChatMessagingConventions.DLQ_ATTACHMENT_PROCESS);
    }

    @Bean
    public Queue chatAttachmentProcessRetryQueue() {
        return buildDurableRetryQueue(
                ChatMessagingConventions.RETRY_QUEUE_ATTACHMENT_PROCESS,
                ChatMessagingConventions.QUEUE_ATTACHMENT_PROCESS);
    }

    @Bean
    public Queue chatAttachmentProcessDeadLetterQueue() {
        return QueueBuilder.durable(ChatMessagingConventions.DLQ_ATTACHMENT_PROCESS).build();
    }

    @Bean
    public Binding chatAttachmentMessageCreatedBinding(
            Queue chatAttachmentProcessQueue, TopicExchange chatEventsExchange) {
        return BindingBuilder.bind(chatAttachmentProcessQueue)
                .to(chatEventsExchange)
                .with(ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED);
    }

    @Bean
    public Binding chatAttachmentMessageRevokedBinding(
            Queue chatAttachmentProcessQueue, TopicExchange chatEventsExchange) {
        return BindingBuilder.bind(chatAttachmentProcessQueue)
                .to(chatEventsExchange)
                .with(ChatMessagingConventions.ROUTING_KEY_MESSAGE_REVOKED);
    }

    @Bean
    public Binding chatAttachmentProcessDeadLetterBinding(
            Queue chatAttachmentProcessDeadLetterQueue, TopicExchange chatDeadLetterExchange) {
        return BindingBuilder.bind(chatAttachmentProcessDeadLetterQueue)
                .to(chatDeadLetterExchange)
                .with(ChatMessagingConventions.DLQ_ATTACHMENT_PROCESS);
    }

    // --- 3. Search Index Consumer Topology ---

    @Bean
    public Queue chatSearchIndexQueue() {
        return buildDurableMainQueue(
                ChatMessagingConventions.QUEUE_SEARCH_INDEX,
                ChatMessagingConventions.DLQ_SEARCH_INDEX);
    }

    @Bean
    public Queue chatSearchIndexRetryQueue() {
        return buildDurableRetryQueue(
                ChatMessagingConventions.RETRY_QUEUE_SEARCH_INDEX,
                ChatMessagingConventions.QUEUE_SEARCH_INDEX);
    }

    @Bean
    public Queue chatSearchIndexDeadLetterQueue() {
        return QueueBuilder.durable(ChatMessagingConventions.DLQ_SEARCH_INDEX).build();
    }

    @Bean
    public Binding chatSearchMessageCreatedBinding(
            Queue chatSearchIndexQueue, TopicExchange chatEventsExchange) {
        return BindingBuilder.bind(chatSearchIndexQueue)
                .to(chatEventsExchange)
                .with(ChatMessagingConventions.ROUTING_KEY_MESSAGE_CREATED);
    }

    @Bean
    public Binding chatSearchMessageEditedBinding(
            Queue chatSearchIndexQueue, TopicExchange chatEventsExchange) {
        return BindingBuilder.bind(chatSearchIndexQueue)
                .to(chatEventsExchange)
                .with(ChatMessagingConventions.ROUTING_KEY_MESSAGE_EDITED);
    }

    @Bean
    public Binding chatSearchMessageRevokedBinding(
            Queue chatSearchIndexQueue, TopicExchange chatEventsExchange) {
        return BindingBuilder.bind(chatSearchIndexQueue)
                .to(chatEventsExchange)
                .with(ChatMessagingConventions.ROUTING_KEY_MESSAGE_REVOKED);
    }

    @Bean
    public Binding chatSearchIndexDeadLetterBinding(
            Queue chatSearchIndexDeadLetterQueue, TopicExchange chatDeadLetterExchange) {
        return BindingBuilder.bind(chatSearchIndexDeadLetterQueue)
                .to(chatDeadLetterExchange)
                .with(ChatMessagingConventions.DLQ_SEARCH_INDEX);
    }

    private Queue buildDurableMainQueue(String queueName, String deadLetterRoutingKey) {
        return QueueBuilder.durable(queueName)
                .deadLetterExchange(ChatMessagingConventions.CHAT_DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(deadLetterRoutingKey)
                .build();
    }

    private Queue buildDurableRetryQueue(String retryQueueName, String targetMainQueueName) {
        // Empty dead-letter exchange routes expired messages back only to the originating queue.
        return QueueBuilder.durable(retryQueueName)
                .deadLetterExchange("")
                .deadLetterRoutingKey(targetMainQueueName)
                .build();
    }
}
