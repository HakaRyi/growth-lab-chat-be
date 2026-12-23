package com.go.go.chat.websocket;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.enums.ChatEventType;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Primary;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

/**
 * Primary STOMP implementation of {@link ChatRealtimePublisher} ({@code F07 / F10 / GOP-63}).
 * Broadcasts locally and fans out via Redis Pub/Sub when distributed realtime is enabled, while
 * isolating broker failures so MongoDB writes never roll back on WebSocket issues.
 */
@Slf4j
@Service
@Primary
@RequiredArgsConstructor
public class ChatRealtimePublisherImpl implements ChatRealtimePublisher {

    private final SimpMessagingTemplate messagingTemplate;
    private final ChatMetrics chatMetrics;
    private final ObjectProvider<ChatRedisRealtimeBridge> redisRealtimeBridgeProvider;

    static ChatRealtimePublisherImpl forTesting(SimpMessagingTemplate messagingTemplate, ChatMetrics chatMetrics) {
        return new ChatRealtimePublisherImpl(messagingTemplate, chatMetrics, emptyBridgeProvider());
    }

    public static String roomDestination(UUID roomId, UUID projectId) {
        return projectId != null
                ? "/topic/projects." + projectId + ".rooms." + roomId
                : "/topic/rooms." + roomId;
    }

    @Override
    public void publishToRoom(UUID roomId, UUID projectId, ChatEventPayload event) {
        if (roomId == null || event == null) {
            return;
        }
        if (event.eventType() == ChatEventType.ROOM_MUTE_UPDATED) {
            log.warn("Blocked room-level broadcast of personal event ROOM_MUTE_UPDATED for room {}", roomId);
            return;
        }
        String destination = roomDestination(roomId, projectId);
        try {
            messagingTemplate.convertAndSend(destination, event);
        } catch (Exception ex) {
            String eventName = event.eventType() != null ? event.eventType().name() : "UNKNOWN";
            log.error("Failed to broadcast WS event {} to room destination {}", eventName, destination, ex);
            chatMetrics.incrementWsBroadcastError(eventName);
        }
        ChatRedisRealtimeBridge bridge = redisRealtimeBridgeProvider != null
                ? redisRealtimeBridgeProvider.getIfAvailable()
                : null;
        if (bridge != null) {
            bridge.publishRoomEvent(roomId, projectId, event);
        }
    }

    @Override
    public void publishToUser(UUID accountId, ChatEventPayload event) {
        if (accountId == null || event == null) {
            return;
        }
        try {
            messagingTemplate.convertAndSendToUser(accountId.toString(), "/queue/chat.notifications", event);
        } catch (Exception ex) {
            String eventName = event.eventType() != null ? event.eventType().name() : "UNKNOWN";
            log.error("Failed to broadcast WS event {} to user {}", eventName, accountId, ex);
            chatMetrics.incrementWsBroadcastError(eventName);
        }
        ChatRedisRealtimeBridge bridge = redisRealtimeBridgeProvider != null
                ? redisRealtimeBridgeProvider.getIfAvailable()
                : null;
        if (bridge != null) {
            bridge.publishUserEvent(accountId, event);
        }
    }

    private static ObjectProvider<ChatRedisRealtimeBridge> emptyBridgeProvider() {
        return new ObjectProvider<>() {
            @Override
            public ChatRedisRealtimeBridge getObject() {
                return null;
            }

            @Override
            public ChatRedisRealtimeBridge getObject(Object... args) {
                return null;
            }

            @Override
            public ChatRedisRealtimeBridge getIfAvailable() {
                return null;
            }

            @Override
            public ChatRedisRealtimeBridge getIfUnique() {
                return null;
            }
        };
    }
}
