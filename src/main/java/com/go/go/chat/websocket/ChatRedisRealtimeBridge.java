package com.go.go.chat.websocket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.config.ChatRedisProperties;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.service.ChatRedisKeyBuilder;
import com.go.go.chat.service.ChatRedisService;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/**
 * Relays chat room events, user notifications, and access revocation signals across Backend
 * Instances over Redis Pub/Sub when {@code app.chat.redis.realtime.enabled=true} ({@code GOP-63}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatRedisRealtimeBridge {

    private final SimpMessagingTemplate messagingTemplate;
    private final ChatMetrics chatMetrics;
    private final ChatSessionRegistryImpl sessionRegistry;
    private final ChatRedisService redisService;
    private final ChatRedisKeyBuilder keyBuilder;
    private final ChatRedisProperties redisProperties;
    private final ObjectProvider<ObjectMapper> objectMapperProvider;

    public void publishRoomEvent(UUID roomId, UUID projectId, ChatEventPayload event) {
        if (!isEnabled() || roomId == null || event == null || event.eventType() == ChatEventType.ROOM_MUTE_UPDATED) {
            return;
        }
        ObjectMapper mapper = resolveMapper();
        try {
            String json = mapper.writeValueAsString(
                    new ChatRedisRoomBroadcastMessage(sessionRegistry.getInstanceId(), roomId, projectId, event));
            redisService.publish(keyBuilder.wsRoomBroadcastChannel(), json);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize room broadcast event {}: {}", event.eventType(), ex.getMessage());
        }
    }

    public void publishUserEvent(UUID accountId, ChatEventPayload event) {
        if (!isEnabled() || accountId == null || event == null) {
            return;
        }
        ObjectMapper mapper = resolveMapper();
        try {
            String json = mapper.writeValueAsString(
                    new ChatRedisUserBroadcastMessage(sessionRegistry.getInstanceId(), accountId, event));
            redisService.publish(keyBuilder.wsUserBroadcastChannel(), json);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize user broadcast event {}: {}", event.eventType(), ex.getMessage());
        }
    }

    public MessageListener roomMessageListener() {
        return (Message message, byte[] pattern) -> handleRoomMessage(new String(message.getBody(), StandardCharsets.UTF_8));
    }

    public MessageListener userMessageListener() {
        return (Message message, byte[] pattern) -> handleUserMessage(new String(message.getBody(), StandardCharsets.UTF_8));
    }

    public MessageListener revocationMessageListener() {
        return (Message message, byte[] pattern) -> handleRevocationMessage(new String(message.getBody(), StandardCharsets.UTF_8));
    }

    public void handleRoomMessage(String rawPayload) {
        if (rawPayload == null || rawPayload.isBlank()) {
            return;
        }
        try {
            ChatRedisRoomBroadcastMessage envelope =
                    resolveMapper().readValue(rawPayload, ChatRedisRoomBroadcastMessage.class);
            if (envelope == null
                    || envelope.roomId() == null
                    || envelope.event() == null
                    || Objects.equals(sessionRegistry.getInstanceId(), envelope.originInstanceId())) {
                return;
            }
            if (envelope.event().eventType() == ChatEventType.ROOM_MUTE_UPDATED) {
                return;
            }
            String destination = ChatRealtimePublisherImpl.roomDestination(envelope.roomId(), envelope.projectId());
            messagingTemplate.convertAndSend(destination, envelope.event());
        } catch (Exception ex) {
            log.warn("Ignoring invalid Redis room Pub/Sub message: {}", ex.getMessage());
            chatMetrics.incrementRedisFallbackError("pubsub_room");
        }
    }

    public void handleUserMessage(String rawPayload) {
        if (rawPayload == null || rawPayload.isBlank()) {
            return;
        }
        try {
            ChatRedisUserBroadcastMessage envelope =
                    resolveMapper().readValue(rawPayload, ChatRedisUserBroadcastMessage.class);
            if (envelope == null
                    || envelope.accountId() == null
                    || envelope.event() == null
                    || Objects.equals(sessionRegistry.getInstanceId(), envelope.originInstanceId())) {
                return;
            }
            messagingTemplate.convertAndSendToUser(
                    envelope.accountId().toString(), "/queue/chat.notifications", envelope.event());
        } catch (Exception ex) {
            log.warn("Ignoring invalid Redis user Pub/Sub message: {}", ex.getMessage());
            chatMetrics.incrementRedisFallbackError("pubsub_user");
        }
    }

    public void handleRevocationMessage(String rawPayload) {
        if (rawPayload == null || rawPayload.isBlank()) {
            return;
        }
        try {
            ChatRedisRevocationMessage signal =
                    resolveMapper().readValue(rawPayload, ChatRedisRevocationMessage.class);
            sessionRegistry.handleRemoteRevocation(signal);
        } catch (Exception ex) {
            log.warn("Ignoring invalid Redis revocation Pub/Sub message: {}", ex.getMessage());
            chatMetrics.incrementRedisFallbackError("pubsub_revoke");
        }
    }

    private boolean isEnabled() {
        return redisProperties != null
                && redisProperties.getRealtime() != null
                && redisProperties.getRealtime().isEnabled();
    }

    private ObjectMapper resolveMapper() {
        ObjectMapper provided = objectMapperProvider.getIfAvailable();
        return provided != null ? provided : new ObjectMapper().findAndRegisterModules();
    }
}
