package com.go.go.chat.config;

import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.chat.websocket.ChatSessionRegistry;
import com.go.go.chat.websocket.StubChatRealtimePublisher;
import com.go.go.chat.websocket.StubChatSessionRegistry;
import org.bson.UuidRepresentation;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.mongodb.autoconfigure.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;

/**
 * Isolates Spring Data MongoDB repository scanning to {@code com.go.go.chat.repository}
 * and enforces BSON {@link UuidRepresentation#STANDARD} across the Chat store.
 */
@Configuration
@EnableMongoRepositories(basePackages = "com.go.go.chat.repository")
public class MongoChatConfig {

    @Bean
    public MongoClientSettingsBuilderCustomizer chatMongoUuidCustomizer() {
        return builder -> builder.uuidRepresentation(UuidRepresentation.STANDARD);
    }

    @Bean
    @ConditionalOnMissingBean(ChatRealtimePublisher.class)
    public ChatRealtimePublisher stubChatRealtimePublisher() {
        return new StubChatRealtimePublisher();
    }

    @Bean
    @ConditionalOnMissingBean(ChatSessionRegistry.class)
    public ChatSessionRegistry stubChatSessionRegistry() {
        return new StubChatSessionRegistry();
    }
}
