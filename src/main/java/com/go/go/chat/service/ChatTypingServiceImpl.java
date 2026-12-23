package com.go.go.chat.service;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatRedisProperties;
import com.go.go.chat.contract.ChatMessageSentEvent;
import com.go.go.chat.dto.ChatTypingEventData;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.exception.AppException;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Coordinates Redis TTL-backed typing indicators (`AC-05`, `AC-06`), automatic clearing on send (`AC-07`),
 * and immediate eviction on WebSocket disconnect or access revocation (`AC-08`).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatTypingServiceImpl implements ChatTypingService {

    private static final long DEFAULT_TTL_SECONDS = 5L;

    private final ChatAccessPolicy chatAccessPolicy;
    private final AccountQueryService accountQueryService;
    private final ObjectProvider<ChatRoomRepository> roomRepositoryProvider;
    private final ObjectProvider<ChatRealtimePublisher> realtimePublisherProvider;
    private final ObjectProvider<ChatRedisService> redisServiceProvider;
    private final ObjectProvider<ChatRedisKeyBuilder> keyBuilderProvider;
    private final ObjectProvider<ChatRedisProperties> redisPropertiesProvider;

    private final Map<UUID, Map<UUID, TypingEntry>> activeTypingByRoom = new ConcurrentHashMap<>();
    private final Map<UUID, Map<UUID, UUID>> activeRoomsByAccount = new ConcurrentHashMap<>();

    @Override
    public void handleTyping(UUID roomId, UUID callerAccountId, boolean typing) {
        if (roomId == null || callerAccountId == null) {
            return;
        }
        AuthorizedRoomContext roomContext;
        try {
            roomContext = chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId);
        } catch (AppException ex) {
            log.debug(
                    "Ignored typing indicator for roomId={} callerAccountId={}: {}",
                    roomId,
                    callerAccountId,
                    ex.getMessage());
            return;
        }

        if (roomContext.room().getRoomType() == ChatRoomType.DM
                && roomContext.room().parsedDirectKey().map(key -> key.isSelfChat()).orElse(false)) {
            return;
        }

        UUID projectId = roomContext.room().getProjectId();
        if (!typing) {
            clearTypingState(roomId, projectId, callerAccountId, true, true);
            return;
        }

        String displayName = resolveDisplayName(callerAccountId);
        Duration ttl = resolveTypingTtl();
        long expiresAtMs = Instant.now().plus(ttl).toEpochMilli();

        activeTypingByRoom
                .computeIfAbsent(roomId, ignored -> new ConcurrentHashMap<>())
                .put(callerAccountId, new TypingEntry(projectId, displayName, expiresAtMs));
        activeRoomsByAccount
                .computeIfAbsent(callerAccountId, ignored -> new ConcurrentHashMap<>())
                .put(roomId, projectId != null ? projectId : Sentinel.NO_PROJECT_ID);

        storeTypingInRedis(roomId, callerAccountId, displayName, ttl, expiresAtMs);
        broadcastTypingEvent(roomId, projectId, callerAccountId, displayName, true);
    }

    @Override
    public Set<UUID> getActiveTypingAccountIds(UUID roomId) {
        if (roomId == null) {
            return Set.of();
        }
        long nowMs = Instant.now().toEpochMilli();
        ChatRedisService redisService = redisServiceProvider.getIfAvailable();
        ChatRedisKeyBuilder keyBuilder = keyBuilderProvider.getIfAvailable();
        if (isTypingRedisEnabled() && redisService != null && keyBuilder != null) {
            Set<String> candidateIds = redisService.zRangeActiveAndPrune(keyBuilder.typingRoomKey(roomId), nowMs);
            if (!candidateIds.isEmpty()) {
                Set<UUID> liveIds = new LinkedHashSet<>();
                for (String rawId : candidateIds) {
                    try {
                        UUID accountId = UUID.fromString(rawId);
                        if (redisService.exists(keyBuilder.typingStateKey(roomId, accountId))) {
                            liveIds.add(accountId);
                        } else {
                            redisService.zRemove(keyBuilder.typingRoomKey(roomId), rawId);
                        }
                    } catch (IllegalArgumentException ignored) {
                        redisService.zRemove(keyBuilder.typingRoomKey(roomId), rawId);
                    }
                }
                return liveIds;
            }
            if (redisService.isAvailable()) {
                return Set.of();
            }
        }

        Map<UUID, TypingEntry> entries = activeTypingByRoom.get(roomId);
        if (entries == null || entries.isEmpty()) {
            return Set.of();
        }
        Set<UUID> active = new LinkedHashSet<>();
        for (Map.Entry<UUID, TypingEntry> entry : entries.entrySet()) {
            if (entry.getValue().expiresAtEpochMs() > nowMs) {
                active.add(entry.getKey());
            }
        }
        return active;
    }

    @Override
    public void clearTypingForRoom(UUID roomId, UUID projectId, UUID accountId, boolean broadcastStop) {
        clearTypingState(roomId, projectId, accountId, false, broadcastStop);
    }

    @Override
    public void clearAllTypingForAccount(UUID accountId) {
        if (accountId == null) {
            return;
        }
        Set<UUID> roomIds = new LinkedHashSet<>();
        Map<UUID, UUID> localRooms = activeRoomsByAccount.remove(accountId);
        if (localRooms != null) {
            roomIds.addAll(localRooms.keySet());
        }

        ChatRedisService redisService = redisServiceProvider.getIfAvailable();
        ChatRedisKeyBuilder keyBuilder = keyBuilderProvider.getIfAvailable();
        if (isTypingRedisEnabled() && redisService != null && keyBuilder != null) {
            String accountKey = keyBuilder.typingAccountRoomsKey(accountId);
            Set<String> redisRoomIds = redisService.zRangeActiveAndPrune(accountKey, 0d);
            for (String rawRoomId : redisRoomIds) {
                try {
                    roomIds.add(UUID.fromString(rawRoomId));
                } catch (IllegalArgumentException ignored) {
                    // Ignore malformed room identifiers
                }
            }
            redisService.delete(accountKey);
        }

        for (UUID roomId : roomIds) {
            UUID cachedProjectId = localRooms != null ? localRooms.get(roomId) : null;
            UUID resolvedProjectId = resolveProjectId(roomId, cachedProjectId);
            clearTypingState(roomId, resolvedProjectId, accountId, false, true);
        }
    }

    @EventListener
    public void onMessageSent(ChatMessageSentEvent event) {
        if (event == null || event.roomId() == null || event.senderAccountId() == null) {
            return;
        }
        clearTypingState(event.roomId(), event.projectId(), event.senderAccountId(), false, true);
    }

    @Scheduled(fixedDelayString = "${app.chat.redis.typing.cleanup-interval-ms:2000}")
    public void sweepExpiredTypingStates() {
        long nowMs = Instant.now().toEpochMilli();
        for (Map.Entry<UUID, Map<UUID, TypingEntry>> roomEntry : activeTypingByRoom.entrySet()) {
            UUID roomId = roomEntry.getKey();
            Map<UUID, TypingEntry> roomTypers = roomEntry.getValue();
            for (Map.Entry<UUID, TypingEntry> typerEntry : Map.copyOf(roomTypers).entrySet()) {
                UUID accountId = typerEntry.getKey();
                TypingEntry state = typerEntry.getValue();
                boolean expiredLocally = state.expiresAtEpochMs() <= nowMs;
                boolean expiredInRedis = !isStateAliveInRedis(roomId, accountId);
                if (expiredLocally || expiredInRedis) {
                    clearTypingState(roomId, state.projectId(), accountId, false, true);
                }
            }
        }
    }

    private void clearTypingState(
            UUID roomId, UUID projectId, UUID accountId, boolean alwaysBroadcast, boolean broadcastStop) {
        if (roomId == null || accountId == null) {
            return;
        }
        TypingEntry removedEntry = removeLocalEntry(roomId, accountId);
        boolean existedInRedis = deleteTypingFromRedis(roomId, accountId);
        if (broadcastStop && (alwaysBroadcast || removedEntry != null || existedInRedis)) {
            UUID resolvedProjectId = projectId != null
                    ? projectId
                    : (removedEntry != null ? removedEntry.projectId() : resolveProjectId(roomId, null));
            String displayName = removedEntry != null && removedEntry.displayName() != null
                    ? removedEntry.displayName()
                    : resolveDisplayName(accountId);
            broadcastTypingEvent(roomId, resolvedProjectId, accountId, displayName, false);
        }
    }

    private TypingEntry removeLocalEntry(UUID roomId, UUID accountId) {
        Map<UUID, TypingEntry> roomTypers = activeTypingByRoom.get(roomId);
        TypingEntry removed = null;
        if (roomTypers != null) {
            removed = roomTypers.remove(accountId);
            if (roomTypers.isEmpty()) {
                activeTypingByRoom.remove(roomId, roomTypers);
            }
        }
        Map<UUID, UUID> accountRooms = activeRoomsByAccount.get(accountId);
        if (accountRooms != null) {
            accountRooms.remove(roomId);
            if (accountRooms.isEmpty()) {
                activeRoomsByAccount.remove(accountId, accountRooms);
            }
        }
        return removed;
    }

    private void storeTypingInRedis(
            UUID roomId, UUID accountId, String displayName, Duration ttl, long expiresAtMs) {
        if (!isTypingRedisEnabled()) {
            return;
        }
        ChatRedisService redisService = redisServiceProvider.getIfAvailable();
        ChatRedisKeyBuilder keyBuilder = keyBuilderProvider.getIfAvailable();
        if (redisService == null || keyBuilder == null) {
            return;
        }
        redisService.set(
                keyBuilder.typingStateKey(roomId, accountId),
                displayName != null ? displayName : "",
                ttl);
        redisService.zAddWithTtl(
                keyBuilder.typingRoomKey(roomId),
                accountId.toString(),
                expiresAtMs,
                ttl.plusSeconds(2));
        redisService.zAddWithTtl(
                keyBuilder.typingAccountRoomsKey(accountId),
                roomId.toString(),
                expiresAtMs,
                ttl.plusSeconds(5));
    }

    private boolean deleteTypingFromRedis(UUID roomId, UUID accountId) {
        if (!isTypingRedisEnabled()) {
            return false;
        }
        ChatRedisService redisService = redisServiceProvider.getIfAvailable();
        ChatRedisKeyBuilder keyBuilder = keyBuilderProvider.getIfAvailable();
        if (redisService == null || keyBuilder == null) {
            return false;
        }
        boolean deleted = redisService.delete(keyBuilder.typingStateKey(roomId, accountId));
        redisService.zRemove(keyBuilder.typingRoomKey(roomId), accountId.toString());
        redisService.zRemove(keyBuilder.typingAccountRoomsKey(accountId), roomId.toString());
        return deleted;
    }

    private boolean isStateAliveInRedis(UUID roomId, UUID accountId) {
        if (!isTypingRedisEnabled()) {
            return true;
        }
        ChatRedisService redisService = redisServiceProvider.getIfAvailable();
        ChatRedisKeyBuilder keyBuilder = keyBuilderProvider.getIfAvailable();
        if (redisService == null || keyBuilder == null || !redisService.isAvailable()) {
            return true;
        }
        return redisService.exists(keyBuilder.typingStateKey(roomId, accountId));
    }

    private void broadcastTypingEvent(
            UUID roomId, UUID projectId, UUID accountId, String displayName, boolean typing) {
        ChatRealtimePublisher realtimePublisher = realtimePublisherProvider.getIfAvailable();
        if (realtimePublisher == null) {
            return;
        }
        ChatEventType eventType = typing ? ChatEventType.TYPING_STARTED : ChatEventType.TYPING_STOPPED;
        ChatTypingEventData data = new ChatTypingEventData(roomId, accountId, displayName, typing);
        realtimePublisher.publishToRoom(
                roomId,
                projectId,
                new ChatEventPayload(eventType, roomId, projectId, Instant.now(), data));
    }

    private UUID resolveProjectId(UUID roomId, UUID cachedProjectId) {
        if (cachedProjectId != null) {
            return Objects.equals(cachedProjectId, Sentinel.NO_PROJECT_ID) ? null : cachedProjectId;
        }
        ChatRoomRepository roomRepository = roomRepositoryProvider.getIfAvailable();
        if (roomRepository == null) {
            return null;
        }
        return roomRepository.findById(roomId).map(ChatRoomDocument::getProjectId).orElse(null);
    }

    private String resolveDisplayName(UUID accountId) {
        Map<UUID, AccountSummary> summaries = accountQueryService.findAccountSummariesByIds(Set.of(accountId));
        AccountSummary summary = summaries != null ? summaries.get(accountId) : null;
        return summary != null ? summary.displayName() : null;
    }

    private boolean isTypingRedisEnabled() {
        ChatRedisProperties props = redisPropertiesProvider.getIfAvailable();
        return props != null && props.getTyping() != null && props.getTyping().isEnabled();
    }

    private Duration resolveTypingTtl() {
        ChatRedisProperties props = redisPropertiesProvider.getIfAvailable();
        long seconds = props != null && props.getTyping() != null
                ? props.getTyping().getTtlSeconds()
                : DEFAULT_TTL_SECONDS;
        return Duration.ofSeconds(Math.max(1L, seconds));
    }

    private record TypingEntry(UUID projectId, String displayName, long expiresAtEpochMs) {}

    private static final class Sentinel {
        private static final UUID NO_PROJECT_ID = new UUID(0L, 0L);
    }
}
