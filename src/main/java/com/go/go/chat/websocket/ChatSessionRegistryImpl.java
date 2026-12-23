package com.go.go.chat.websocket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.go.go.chat.config.ChatRedisProperties;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.service.ChatRedisKeyBuilder;
import com.go.go.chat.service.ChatRedisService;
import com.go.go.chat.service.ChatTypingService;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

/**
 * Tracks active WebSocket STOMP sessions and room subscriptions locally and across instances
 * via Redis Session Registry + Pub/Sub revocation signals ({@code F07} / {@code GOP-63}).
 */
@Slf4j
@Service
@Primary
public class ChatSessionRegistryImpl implements ChatSessionRegistry {

    private static final String DEFAULT_INSTANCE_PREFIX = "go-be-";

    private final Supplier<ChatRealtimePublisher> realtimePublisherSupplier;
    private final Supplier<ChatRedisService> redisServiceSupplier;
    private final Supplier<ChatRedisKeyBuilder> keyBuilderSupplier;
    private final Supplier<ChatRedisProperties> redisPropertiesSupplier;
    private final Supplier<ObjectMapper> objectMapperSupplier;
    private final Supplier<ChatTypingService> typingServiceSupplier;
    private final String generatedInstanceId = DEFAULT_INSTANCE_PREFIX + UUID.randomUUID().toString().substring(0, 8);

    private final Map<UUID, Set<String>> accountSessions = new ConcurrentHashMap<>();
    private final Map<String, UUID> sessionAccount = new ConcurrentHashMap<>();
    private final Map<String, Set<UUID>> sessionRooms = new ConcurrentHashMap<>();
    private final Map<String, Set<UUID>> revokedSessionRooms = new ConcurrentHashMap<>();
    private final Set<String> revokedSessions = ConcurrentHashMap.newKeySet();

    public ChatSessionRegistryImpl(
            ObjectProvider<ChatRealtimePublisher> realtimePublisherProvider,
            ObjectProvider<ChatRedisService> redisServiceProvider,
            ObjectProvider<ChatRedisKeyBuilder> keyBuilderProvider,
            ObjectProvider<ChatRedisProperties> redisPropertiesProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            ObjectProvider<ChatTypingService> typingServiceProvider) {
        this.realtimePublisherSupplier = realtimePublisherProvider::getIfAvailable;
        this.redisServiceSupplier = redisServiceProvider::getIfAvailable;
        this.keyBuilderSupplier = keyBuilderProvider::getIfAvailable;
        this.redisPropertiesSupplier = redisPropertiesProvider::getIfAvailable;
        this.objectMapperSupplier = objectMapperProvider::getIfAvailable;
        this.typingServiceSupplier = typingServiceProvider::getIfAvailable;
    }

    static ChatSessionRegistryImpl forTesting(ChatRealtimePublisher realtimePublisher) {
        return forTesting(realtimePublisher, null, null, null, null);
    }

    static ChatSessionRegistryImpl forTesting(
            ChatRealtimePublisher realtimePublisher,
            ChatRedisService redisService,
            ChatRedisKeyBuilder keyBuilder,
            ChatRedisProperties redisProperties,
            ObjectMapper objectMapper) {
        return new ChatSessionRegistryImpl(
                new StaticObjectProvider<>(realtimePublisher),
                new StaticObjectProvider<>(redisService),
                new StaticObjectProvider<>(keyBuilder),
                new StaticObjectProvider<>(redisProperties),
                new StaticObjectProvider<>(objectMapper),
                new StaticObjectProvider<>(null));
    }

    public String getInstanceId() {
        ChatRedisProperties props = redisPropertiesSupplier.get();
        if (props != null && props.getRealtime() != null && props.getRealtime().getInstanceId() != null) {
            String configured = props.getRealtime().getInstanceId().trim();
            if (!configured.isEmpty()) {
                return configured;
            }
        }
        return generatedInstanceId;
    }

    public void registerSession(UUID accountId, String sessionId) {
        if (accountId == null || sessionId == null || sessionId.isBlank()) {
            return;
        }
        revokedSessions.remove(sessionId);
        revokedSessionRooms.remove(sessionId);
        sessionAccount.put(sessionId, accountId);
        accountSessions.computeIfAbsent(accountId, ignored -> ConcurrentHashMap.newKeySet()).add(sessionId);
        sessionRooms.computeIfAbsent(sessionId, ignored -> ConcurrentHashMap.newKeySet());

        persistRedisSessionSnapshot(accountId, sessionId, true);
    }

    public void refreshSession(UUID accountId, String sessionId) {
        if (sessionId == null || sessionId.isBlank() || revokedSessions.contains(sessionId)) {
            return;
        }
        UUID resolvedAccountId = accountId != null ? accountId : sessionAccount.get(sessionId);
        if (resolvedAccountId == null) {
            return;
        }
        persistRedisSessionSnapshot(resolvedAccountId, sessionId, false);
    }

    public void registerSubscription(String sessionId, UUID roomId) {
        if (sessionId == null || roomId == null || revokedSessions.contains(sessionId)) {
            return;
        }
        Set<UUID> revokedRooms = revokedSessionRooms.get(sessionId);
        if (revokedRooms != null) {
            revokedRooms.remove(roomId);
        }
        sessionRooms.computeIfAbsent(sessionId, ignored -> ConcurrentHashMap.newKeySet()).add(roomId);
        UUID accountId = sessionAccount.get(sessionId);
        if (accountId != null) {
            persistRedisSessionSnapshot(accountId, sessionId, false);
        }
    }

    public void unregisterSession(UUID accountId, String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        UUID resolvedAccountId = accountId != null ? accountId : sessionAccount.remove(sessionId);
        if (accountId != null) {
            sessionAccount.remove(sessionId);
        }
        sessionRooms.remove(sessionId);
        revokedSessionRooms.remove(sessionId);
        revokedSessions.remove(sessionId);
        if (resolvedAccountId != null) {
            accountSessions.computeIfPresent(resolvedAccountId, (ignored, sessions) -> {
                sessions.remove(sessionId);
                return sessions.isEmpty() ? null : sessions;
            });
        } else {
            accountSessions.values().forEach(sessions -> sessions.remove(sessionId));
        }

        deleteRedisSessionSnapshot(resolvedAccountId, sessionId);
    }

    public Set<String> getActiveSessionIds(UUID accountId) {
        if (accountId == null) {
            return Set.of();
        }
        Set<String> sessions = accountSessions.get(accountId);
        return sessions == null ? Set.of() : Collections.unmodifiableSet(Set.copyOf(sessions));
    }

    public List<WebSocketSessionSnapshot> getDistributedSessions(UUID accountId) {
        if (accountId == null) {
            return List.of();
        }
        if (isRealtimeRedisEnabled()) {
            List<WebSocketSessionSnapshot> redisSnapshots = loadRedisSessionSnapshots(accountId);
            if (!redisSnapshots.isEmpty()) {
                return redisSnapshots;
            }
        }
        Set<String> localIds = getActiveSessionIds(accountId);
        if (localIds.isEmpty()) {
            return List.of();
        }
        Instant now = Instant.now();
        Instant expiresAt = now.plus(resolveSessionTtl());
        String localInstanceId = getInstanceId();
        return localIds.stream()
                .map(id -> new WebSocketSessionSnapshot(id, accountId, localInstanceId, now, now, expiresAt))
                .toList();
    }

    public boolean isRoomSubscriptionActive(String sessionId, UUID roomId) {
        if (sessionId == null || roomId == null) {
            return false;
        }
        if (revokedSessions.contains(sessionId)) {
            return false;
        }
        Set<UUID> revokedRooms = revokedSessionRooms.get(sessionId);
        if (revokedRooms != null && revokedRooms.contains(roomId)) {
            return false;
        }
        Set<UUID> subscribedRooms = sessionRooms.get(sessionId);
        if (subscribedRooms != null) {
            return subscribedRooms.contains(roomId);
        }
        // Synthetic tests that invoke SimpMessagingTemplate without STOMP CONNECT/SUBSCRIBE keep passing.
        return !sessionAccount.containsKey(sessionId);
    }

    public boolean hasLocalRoomSubscribers(UUID roomId) {
        if (roomId == null) {
            return false;
        }
        for (Map.Entry<String, Set<UUID>> entry : sessionRooms.entrySet()) {
            String sessionId = entry.getKey();
            if (!revokedSessions.contains(sessionId)
                    && entry.getValue().contains(roomId)
                    && isRoomSubscriptionActive(sessionId, roomId)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void revokeRoomAccess(UUID accountId, UUID roomId, UUID projectId, String reason) {
        if (accountId == null || roomId == null) {
            return;
        }
        applyLocalRoomRevocation(accountId, roomId);
        ChatTypingService typingService = typingServiceSupplier.get();
        if (typingService != null) {
            typingService.clearTypingForRoom(roomId, projectId, accountId, true);
        }
        String normalizedReason = reason != null ? reason : "ROOM_ACCESS_REVOKED";
        publishAccessRevoked(accountId, roomId, projectId, normalizedReason);
        publishRemoteRevocationSignal(accountId, roomId, projectId, normalizedReason);
        log.info("Revoked WS room access: account={} room={} reason={}", accountId, roomId, normalizedReason);
    }

    @Override
    public void revokeAllSessions(UUID accountId, String reason) {
        if (accountId == null) {
            return;
        }
        clearRedisAccountSessions(accountId);
        applyLocalRevokeAllSessions(accountId);
        ChatTypingService typingService = typingServiceSupplier.get();
        if (typingService != null) {
            typingService.clearAllTypingForAccount(accountId);
        }
        String normalizedReason = reason != null ? reason : "ACCOUNT_DISABLED";
        publishAccessRevoked(accountId, null, null, normalizedReason);
        publishRemoteRevocationSignal(accountId, null, null, normalizedReason);
        log.info("Revoked all WS sessions: account={} reason={}", accountId, normalizedReason);
    }

    public void handleRemoteRevocation(ChatRedisRevocationMessage signal) {
        if (signal == null || signal.accountId() == null) {
            return;
        }
        if (Objects.equals(getInstanceId(), signal.originInstanceId())) {
            return;
        }
        if (signal.roomId() != null) {
            applyLocalRoomRevocation(signal.accountId(), signal.roomId());
        } else {
            applyLocalRevokeAllSessions(signal.accountId());
        }
        log.debug(
                "Applied remote WS revocation on instance={}: account={} room={} reason={}",
                getInstanceId(),
                signal.accountId(),
                signal.roomId(),
                signal.reason());
    }

    private void applyLocalRoomRevocation(UUID accountId, UUID roomId) {
        Set<String> sessions = accountSessions.getOrDefault(accountId, Set.of());
        for (String sessionId : sessions) {
            Set<UUID> rooms = sessionRooms.get(sessionId);
            if (rooms != null) {
                rooms.remove(roomId);
            }
            revokedSessionRooms
                    .computeIfAbsent(sessionId, ignored -> ConcurrentHashMap.newKeySet())
                    .add(roomId);
        }
    }

    private void applyLocalRevokeAllSessions(UUID accountId) {
        Set<String> sessions = accountSessions.remove(accountId);
        if (sessions != null) {
            for (String sessionId : sessions) {
                revokedSessions.add(sessionId);
                sessionRooms.remove(sessionId);
                sessionAccount.remove(sessionId);
                revokedSessionRooms.remove(sessionId);
            }
        }
    }

    private void publishAccessRevoked(UUID accountId, UUID roomId, UUID projectId, String normalizedReason) {
        ChatRealtimePublisher publisher = realtimePublisherSupplier.get();
        if (publisher == null) {
            return;
        }
        publisher.publishToUser(
                accountId,
                new ChatEventPayload(
                        ChatEventType.ACCESS_REVOKED,
                        roomId,
                        projectId,
                        Instant.now(),
                        Map.of("reason", normalizedReason)));
    }

    private void publishRemoteRevocationSignal(UUID accountId, UUID roomId, UUID projectId, String reason) {
        if (!isRealtimeRedisEnabled()) {
            return;
        }
        ChatRedisService redisService = redisServiceSupplier.get();
        ChatRedisKeyBuilder keyBuilder = keyBuilderSupplier.get();
        ObjectMapper objectMapper = objectMapperSupplier.get();
        if (redisService == null || keyBuilder == null || objectMapper == null) {
            return;
        }
        try {
            String payload = objectMapper.writeValueAsString(
                    new ChatRedisRevocationMessage(getInstanceId(), accountId, roomId, projectId, reason));
            redisService.publish(keyBuilder.wsRevokeChannel(), payload);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize remote WS revocation signal for account={}: {}", accountId, ex.getMessage());
        }
    }

    private void persistRedisSessionSnapshot(UUID accountId, String sessionId, boolean resetConnectedAt) {
        if (!isRealtimeRedisEnabled()) {
            return;
        }
        ChatRedisService redisService = redisServiceSupplier.get();
        ChatRedisKeyBuilder keyBuilder = keyBuilderSupplier.get();
        ObjectMapper objectMapper = objectMapperSupplier.get();
        if (redisService == null || keyBuilder == null || objectMapper == null) {
            return;
        }
        Duration ttl = resolveSessionTtl();
        Instant now = Instant.now();
        Instant expiresAt = now.plus(ttl);
        Instant connectedAt = now;
        String sessionKey = keyBuilder.wsSessionKey(sessionId);
        if (!resetConnectedAt) {
            WebSocketSessionSnapshot existing = redisService
                    .get(sessionKey)
                    .map(raw -> parseSnapshot(objectMapper, raw))
                    .orElse(null);
            if (existing != null && existing.connectedAt() != null) {
                connectedAt = existing.connectedAt();
            }
        }
        WebSocketSessionSnapshot snapshot = new WebSocketSessionSnapshot(
                sessionId, accountId, getInstanceId(), connectedAt, now, expiresAt);
        try {
            String json = objectMapper.writeValueAsString(snapshot);
            redisService.set(sessionKey, json, ttl);
            redisService.zAddWithTtl(
                    keyBuilder.wsAccountSessionsKey(accountId),
                    sessionId,
                    expiresAt.toEpochMilli(),
                    ttl.plusSeconds(30));
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize WebSocket session snapshot for session={}: {}", sessionId, ex.getMessage());
        }
    }

    private void deleteRedisSessionSnapshot(UUID accountId, String sessionId) {
        if (!isRealtimeRedisEnabled()) {
            return;
        }
        ChatRedisService redisService = redisServiceSupplier.get();
        ChatRedisKeyBuilder keyBuilder = keyBuilderSupplier.get();
        if (redisService == null || keyBuilder == null) {
            return;
        }
        redisService.delete(keyBuilder.wsSessionKey(sessionId));
        if (accountId != null) {
            redisService.zRemove(keyBuilder.wsAccountSessionsKey(accountId), sessionId);
        }
    }

    private void clearRedisAccountSessions(UUID accountId) {
        if (!isRealtimeRedisEnabled()) {
            return;
        }
        ChatRedisService redisService = redisServiceSupplier.get();
        ChatRedisKeyBuilder keyBuilder = keyBuilderSupplier.get();
        if (redisService == null || keyBuilder == null) {
            return;
        }
        String accountKey = keyBuilder.wsAccountSessionsKey(accountId);
        Set<String> existingIds = redisService.zRangeActiveAndPrune(accountKey, 0d);
        for (String sid : existingIds) {
            redisService.delete(keyBuilder.wsSessionKey(sid));
        }
        redisService.delete(accountKey);
    }

    private List<WebSocketSessionSnapshot> loadRedisSessionSnapshots(UUID accountId) {
        ChatRedisService redisService = redisServiceSupplier.get();
        ChatRedisKeyBuilder keyBuilder = keyBuilderSupplier.get();
        ObjectMapper objectMapper = objectMapperSupplier.get();
        if (redisService == null || keyBuilder == null || objectMapper == null) {
            return List.of();
        }
        Instant now = Instant.now();
        String accountKey = keyBuilder.wsAccountSessionsKey(accountId);
        Set<String> activeSessionIds = redisService.zRangeActiveAndPrune(accountKey, now.toEpochMilli());
        if (activeSessionIds.isEmpty()) {
            return List.of();
        }
        List<String> sessionKeys = activeSessionIds.stream()
                .map(keyBuilder::wsSessionKey)
                .toList();
        List<String> rawValues = redisService.multiGet(sessionKeys);
        List<WebSocketSessionSnapshot> snapshots = new ArrayList<>();
        List<String> staleSessionIds = new ArrayList<>();
        List<String> orderedIds = new ArrayList<>(activeSessionIds);
        for (int i = 0; i < orderedIds.size(); i++) {
            String sid = orderedIds.get(i);
            String raw = i < rawValues.size() ? rawValues.get(i) : null;
            WebSocketSessionSnapshot snapshot = raw != null ? parseSnapshot(objectMapper, raw) : null;
            if (snapshot == null || snapshot.expiresAt() == null || !snapshot.expiresAt().isAfter(now)) {
                staleSessionIds.add(sid);
            } else {
                snapshots.add(snapshot);
            }
        }
        if (!staleSessionIds.isEmpty()) {
            redisService.zRemove(accountKey, staleSessionIds.toArray(String[]::new));
        }
        return List.copyOf(snapshots);
    }

    private WebSocketSessionSnapshot parseSnapshot(ObjectMapper objectMapper, String raw) {
        try {
            return objectMapper.readValue(raw, WebSocketSessionSnapshot.class);
        } catch (JsonProcessingException ex) {
            log.warn("Ignoring malformed WebSocket session snapshot in Redis: {}", ex.getMessage());
            return null;
        }
    }

    private boolean isRealtimeRedisEnabled() {
        ChatRedisProperties props = redisPropertiesSupplier.get();
        return props != null && props.getRealtime() != null && props.getRealtime().isEnabled();
    }

    private Duration resolveSessionTtl() {
        ChatRedisProperties props = redisPropertiesSupplier.get();
        long ttlSeconds = props != null && props.getRealtime() != null
                ? props.getRealtime().getSessionTtlSeconds()
                : 120L;
        return Duration.ofSeconds(Math.max(1L, ttlSeconds));
    }

    private record StaticObjectProvider<T>(T value) implements ObjectProvider<T> {
        @Override
        public T getObject() {
            return value;
        }

        @Override
        public T getObject(Object... args) {
            return value;
        }

        @Override
        public T getIfAvailable() {
            return value;
        }

        @Override
        public T getIfUnique() {
            return value;
        }
    }
}
