package com.go.go.chat.messaging;

import com.go.go.chat.config.ChatConsumerProperties;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares isolated {@link SimpleRabbitListenerContainerFactory} instances per functional consumer group
 * with {@link AcknowledgeMode#MANUAL} and task-appropriate prefetch/concurrency settings (AC-02, AC-10, AC-11).
 */
@Configuration
@EnableConfigurationProperties(ChatConsumerProperties.class)
@ConditionalOnProperty(prefix = "app.messaging.rabbitmq", name = "enabled", havingValue = "true")
public class ChatRabbitConsumerContainerConfig {

    @Bean(name = "notificationRabbitListenerContainerFactory")
    public SimpleRabbitListenerContainerFactory notificationRabbitListenerContainerFactory(
            ConnectionFactory connectionFactory,
            MessageConverter rabbitJsonMessageConverter,
            ChatConsumerProperties consumerProperties) {
        return buildManualFactory(
                connectionFactory,
                rabbitJsonMessageConverter,
                consumerProperties.getNotificationPrefetch(),
                consumerProperties.getNotificationConcurrency(),
                consumerProperties.getNotificationMaxConcurrency());
    }

    @Bean(name = "attachmentRabbitListenerContainerFactory")
    public SimpleRabbitListenerContainerFactory attachmentRabbitListenerContainerFactory(
            ConnectionFactory connectionFactory,
            MessageConverter rabbitJsonMessageConverter,
            ChatConsumerProperties consumerProperties) {
        return buildManualFactory(
                connectionFactory,
                rabbitJsonMessageConverter,
                consumerProperties.getAttachmentPrefetch(),
                consumerProperties.getAttachmentConcurrency(),
                consumerProperties.getAttachmentMaxConcurrency());
    }

    @Bean(name = "searchRabbitListenerContainerFactory")
    public SimpleRabbitListenerContainerFactory searchRabbitListenerContainerFactory(
            ConnectionFactory connectionFactory,
            MessageConverter rabbitJsonMessageConverter,
            ChatConsumerProperties consumerProperties) {
        return buildManualFactory(
                connectionFactory,
                rabbitJsonMessageConverter,
                consumerProperties.getSearchPrefetch(),
                consumerProperties.getSearchConcurrency(),
                consumerProperties.getSearchMaxConcurrency());
    }

    private SimpleRabbitListenerContainerFactory buildManualFactory(
            ConnectionFactory connectionFactory,
            MessageConverter messageConverter,
            int prefetchCount,
            int concurrentConsumers,
            int maxConcurrentConsumers) {
        SimpleRabbitListenerContainerFactory containerFactory = new SimpleRabbitListenerContainerFactory();
        containerFactory.setConnectionFactory(connectionFactory);
        containerFactory.setMessageConverter(messageConverter);
        containerFactory.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        containerFactory.setDefaultRequeueRejected(false);
        containerFactory.setPrefetchCount(Math.max(1, prefetchCount));
        int normalizedConcurrency = Math.max(1, concurrentConsumers);
        containerFactory.setConcurrentConsumers(normalizedConcurrency);
        containerFactory.setMaxConcurrentConsumers(Math.max(normalizedConcurrency, maxConcurrentConsumers));
        return containerFactory;
    }
}
