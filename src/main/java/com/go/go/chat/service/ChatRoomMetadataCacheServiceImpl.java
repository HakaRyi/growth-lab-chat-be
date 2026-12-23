package com.go.go.chat.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.config.ChatRedisProperties;
import com.go.go.chat.contract.ChatRoomMetadataCacheSnapshot;
import com.go.go.chat.contract.ChatRoomMetadataChangedEvent;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.repository.ChatRoomRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Implements cache-aside Room/Channel Metadata caching on top of {@link ChatRedisService}
 * with authoritative MongoDB fallback whenever cache misses or Redis is unavailable.
 */
@Slf4j
@Service
public class ChatRoomMetadataCacheServiceImpl implements ChatRoomMetadataCacheService {

    private static final String METRIC_RESOURCE = "room_metadata";

    private final ChatRedisService redisService;
    private final ChatRedisKeyBuilder keyBuilder;
    private final ChatRedisProperties redisProperties;
    private final ChatRoomRepository chatRoomRepository;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<ChatMetrics> chatMetricsProvider;

    public ChatRoomMetadataCacheServiceImpl(
            ChatRedisService redisService,
            ChatRedisKeyBuilder keyBuilder,
            ChatRedisProperties redisProperties,
            ChatRoomRepository chatRoomRepository,
            ObjectMapper objectMapper) {
        this(redisService, keyBuilder, redisProperties, chatRoomRepository, objectMapper, null);
    }

    @Autowired
    public ChatRoomMetadataCacheServiceImpl(
            ChatRedisService redisService,
            ChatRedisKeyBuilder keyBuilder,
            ChatRedisProperties redisProperties,
            ChatRoomRepository chatRoomRepository,
            ObjectMapper objectMapper,
            ObjectProvider<ChatMetrics> chatMetricsProvider) {
        this.redisService = redisService;
        this.keyBuilder = keyBuilder;
        this.redisProperties = redisProperties;
        this.chatRoomRepository = chatRoomRepository;
        this.objectMapper = objectMapper;
        this.chatMetricsProvider = chatMetricsProvider;
    }

    @Override
    public Optional<ChatRoomMetadataCacheSnapshot> getOrLoad(UUID roomId) {
        if (roomId == null) {
            return Optional.empty();
        }
        boolean cacheEnabled = redisProperties.getCache().isEnabled();
        String cacheKey = keyBuilder.roomMetadataKey(roomId);

        if (cacheEnabled) {
            Optional<String> cachedJson = redisService.get(cacheKey);
            if (cachedJson.isPresent()) {
                try {
                    ChatRoomMetadataCacheSnapshot cachedSnapshot =
                            objectMapper.readValue(cachedJson.get(), ChatRoomMetadataCacheSnapshot.class);
                    recordCacheHit();
                    return Optional.of(cachedSnapshot);
                } catch (JsonProcessingException ex) {
                    log.warn("Corrupted cached room metadata for roomId={}, evicting and reloading from MongoDB", roomId);
                    redisService.delete(cacheKey);
                }
            }
            recordCacheMiss();
        }

        Optional<ChatRoomDocument> roomOpt = chatRoomRepository.findById(roomId);
        if (roomOpt.isEmpty()) {
            return Optional.empty();
        }
        ChatRoomMetadataCacheSnapshot snapshot = toSnapshot(roomOpt.get(), Instant.now());
        if (cacheEnabled) {
            writeSnapshot(cacheKey, snapshot);
        }
        return Optional.of(snapshot);
    }

    @Override
    public void put(ChatRoomDocument room) {
        if (room == null || room.getId() == null || !redisProperties.getCache().isEnabled()) {
            return;
        }
        ChatRoomMetadataCacheSnapshot snapshot = toSnapshot(room, Instant.now());
        writeSnapshot(keyBuilder.roomMetadataKey(room.getId()), snapshot);
    }

    @Override
    public void invalidate(UUID roomId) {
        if (roomId == null || !redisProperties.getCache().isEnabled()) {
            return;
        }
        redisService.delete(keyBuilder.roomMetadataKey(roomId));
        redisService.publish(keyBuilder.roomInvalidationChannel(), roomId.toString());
        recordCacheInvalidation();
    }

    private void recordCacheHit() {
        ChatMetrics chatMetrics = chatMetricsProvider != null ? chatMetricsProvider.getIfAvailable() : null;
        if (chatMetrics != null) {
            chatMetrics.incrementCacheHit(METRIC_RESOURCE);
        }
    }

    private void recordCacheMiss() {
        ChatMetrics chatMetrics = chatMetricsProvider != null ? chatMetricsProvider.getIfAvailable() : null;
        if (chatMetrics != null) {
            chatMetrics.incrementCacheMiss(METRIC_RESOURCE);
        }
    }

    private void recordCacheInvalidation() {
        ChatMetrics chatMetrics = chatMetricsProvider != null ? chatMetricsProvider.getIfAvailable() : null;
        if (chatMetrics != null) {
            chatMetrics.incrementCacheInvalidation(METRIC_RESOURCE);
        }
    }

    @EventListener
    public void onRoomMetadataChanged(ChatRoomMetadataChangedEvent event) {
        if (event != null && event.roomId() != null) {
            invalidate(event.roomId());
        }
    }

    private void writeSnapshot(String cacheKey, ChatRoomMetadataCacheSnapshot snapshot) {
        try {
            String serialized = objectMapper.writeValueAsString(snapshot);
            Duration ttl = Duration.ofSeconds(
                    Math.max(1L, redisProperties.getCache().getRoomMetadataTtlSeconds()));
            redisService.set(cacheKey, serialized, ttl);
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize room metadata cache snapshot for roomId={}", snapshot.roomId(), ex);
        }
    }

    private static ChatRoomMetadataCacheSnapshot toSnapshot(ChatRoomDocument room, Instant now) {
        return new ChatRoomMetadataCacheSnapshot(
                room.getId(),
                room.getRoomType(),
                room.getProjectId(),
                room.isDefault(),
                room.getStatus(),
                room.getName(),
                room.getDescription(),
                room.isRequireApproval(),
                room.isArchived(),
                room.getUpdatedAt(),
                now,
                room.getAvatarAttachmentId(),
                room.getAvatarUrl());
    }
}
