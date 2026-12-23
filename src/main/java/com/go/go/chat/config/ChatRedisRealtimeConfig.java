package com.go.go.chat.config;

import com.go.go.chat.service.ChatRedisKeyBuilder;
import com.go.go.chat.websocket.ChatRedisRealtimeBridge;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Activates Redis Pub/Sub subscriptions for distributed WebSocket coordination when
 * {@code app.chat.redis.realtime.enabled=true} ({@code GOP-63 AC-07}).
 */
@Configuration
@ConditionalOnProperty(prefix = "app.chat.redis.realtime", name = "enabled", havingValue = "true")
public class ChatRedisRealtimeConfig {

    @Bean(name = "chatRedisRealtimeListenerContainer")
    public RedisMessageListenerContainer chatRedisRealtimeListenerContainer(
            RedisConnectionFactory redisConnectionFactory,
            ChatRedisRealtimeBridge realtimeBridge,
            ChatRedisKeyBuilder keyBuilder) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(redisConnectionFactory);
        container.addMessageListener(
                realtimeBridge.roomMessageListener(), new ChannelTopic(keyBuilder.wsRoomBroadcastChannel()));
        container.addMessageListener(
                realtimeBridge.userMessageListener(), new ChannelTopic(keyBuilder.wsUserBroadcastChannel()));
        container.addMessageListener(
                realtimeBridge.revocationMessageListener(), new ChannelTopic(keyBuilder.wsRevokeChannel()));
        return container;
    }
}
