package com.go.go.common.messaging;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.amqp.autoconfigure.RabbitTemplateCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Central RabbitMQ messaging configuration: Jackson 3 JSON converter, shared
 * {@link RabbitTemplateCustomizer} with mandatory routing and return logging,
 * and {@link EventPublisher} bean wiring.
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(RabbitMessagingProperties.class)
public class RabbitMessagingConfig {

    @Bean
    public MessageConverter rabbitJsonMessageConverter(ObjectProvider<JsonMapper> jsonMapperProvider) {
        JsonMapper jsonMapper = jsonMapperProvider.getIfAvailable(
                () -> JsonMapper.builder().findAndAddModules().build());
        return new JacksonJsonMessageConverter(
                jsonMapper,
                "com.go.go.common.messaging",
                "com.go.go.chat.messaging",
                "java.util",
                "java.time",
                "java.lang"
        );
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.messaging.rabbitmq", name = "enabled", havingValue = "true")
    public RabbitTemplateCustomizer rabbitTemplateCustomizer(
            MessageConverter rabbitJsonMessageConverter,
            MessagingMetrics messagingMetrics
    ) {
        return rabbitTemplate -> {
            rabbitTemplate.setMessageConverter(rabbitJsonMessageConverter);
            rabbitTemplate.setMandatory(true);
            rabbitTemplate.setReturnsCallback(returnedMessage -> {
                Message returnedAmqpMessage = returnedMessage.getMessage();
                String messageId = returnedAmqpMessage != null && returnedAmqpMessage.getMessageProperties() != null
                        ? returnedAmqpMessage.getMessageProperties().getMessageId()
                        : null;
                log.warn(
                        "RabbitMQ returned unroutable message: exchange={}, routingKey={}, replyCode={}, replyText={}, messageId={}",
                        returnedMessage.getExchange(),
                        returnedMessage.getRoutingKey(),
                        returnedMessage.getReplyCode(),
                        returnedMessage.getReplyText(),
                        messageId
                );
                messagingMetrics.incrementPublishReturned(
                        returnedMessage.getExchange(),
                        returnedMessage.getRoutingKey()
                );
            });
        };
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.messaging.rabbitmq", name = "enabled", havingValue = "true")
    public EventPublisher rabbitEventPublisher(
            org.springframework.amqp.rabbit.core.RabbitTemplate rabbitTemplate,
            SensitivePayloadGuard sensitivePayloadGuard,
            MessagingMetrics messagingMetrics,
            RabbitMessagingProperties messagingProperties
    ) {
        return new RabbitEventPublisher(
                rabbitTemplate,
                sensitivePayloadGuard,
                messagingMetrics,
                messagingProperties
        );
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "app.messaging.rabbitmq",
            name = "enabled",
            havingValue = "false",
            matchIfMissing = true
    )
    public EventPublisher disabledEventPublisher(
            SensitivePayloadGuard sensitivePayloadGuard,
            MessagingMetrics messagingMetrics
    ) {
        return new DisabledEventPublisher(sensitivePayloadGuard, messagingMetrics);
    }
}
