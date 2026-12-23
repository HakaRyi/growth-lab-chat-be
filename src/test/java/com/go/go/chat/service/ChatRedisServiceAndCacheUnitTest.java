package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.config.ChatRedisProperties;
import com.go.go.chat.contract.ChatRoomMetadataCacheSnapshot;
import com.go.go.chat.contract.ChatRoomMetadataChangedEvent;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.repository.ChatRoomRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/** Unit tests for {@link ChatRedisKeyBuilder}, {@link ChatRedisServiceImpl}, and {@link ChatRoomMetadataCacheServiceImpl}. */
class ChatRedisServiceAndCacheUnitTest {

    private ChatRedisProperties redisProperties;
    private ChatRedisKeyBuilder keyBuilder;
    private StringRedisTemplate stringRedisTemplate;
    private ValueOperations<String, String> valueOperations;
    private ChatMetrics chatMetrics;
    private ChatRedisServiceImpl redisService;
    private ChatRoomRepository roomRepository;
    private ObjectMapper objectMapper;
    private ChatRoomMetadataCacheServiceImpl cacheService;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redisProperties = new ChatRedisProperties();
        redisProperties.setKeyPrefix("go:chat");
        redisProperties.getCache().setEnabled(true);
        redisProperties.getCache().setRoomMetadataTtlSeconds(300);

        keyBuilder = new ChatRedisKeyBuilder(redisProperties);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);

        chatMetrics = new ChatMetrics(new SimpleMeterRegistry());
        redisService = new ChatRedisServiceImpl(stringRedisTemplate, chatMetrics);

        roomRepository = mock(ChatRoomRepository.class);
        objectMapper = new ObjectMapper().findAndRegisterModules();
        cacheService = new ChatRoomMetadataCacheServiceImpl(
                redisService, keyBuilder, redisProperties, roomRepository, objectMapper);
    }

    @Test
    void keyBuilderFormatsConsistentNamespaceAndRejectsUnsafeSegments() {
        UUID roomId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        assertThat(keyBuilder.roomMetadataKey(roomId)).isEqualTo("go:chat:cache:room:" + roomId);
        assertThat(keyBuilder.rateLimitKey("send-msg", accountId))
                .isEqualTo("go:chat:ratelimit:send-msg:" + accountId);
        assertThat(keyBuilder.wsRoomBroadcastChannel()).isEqualTo("go:chat:ws:pubsub:room-events");

        assertThatThrownBy(() -> keyBuilder.key("cache", "room", "bad*pattern"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> keyBuilder.key(" ", "room", "abc"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void redisServiceCrudAndFallbackHandleOutagesWithoutThrowing() {
        when(valueOperations.get("go:chat:cache:room:1")).thenReturn("{\"name\":\"Team\"}");
        assertThat(redisService.get("go:chat:cache:room:1")).contains("{\"name\":\"Team\"}");

        when(stringRedisTemplate.hasKey("go:chat:cache:room:1")).thenReturn(true);
        assertThat(redisService.exists("go:chat:cache:room:1")).isTrue();

        when(stringRedisTemplate.getExpire("go:chat:cache:room:1", TimeUnit.MILLISECONDS))
                .thenReturn(15_000L);
        assertThat(redisService.getTtl("go:chat:cache:room:1")).contains(Duration.ofSeconds(15));

        when(valueOperations.get("go:chat:down"))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));
        assertThat(redisService.get("go:chat:down")).isEmpty();

        doThrow(new RedisConnectionFailureException("Connection refused"))
                .when(valueOperations)
                .set(anyString(), anyString(), any(Duration.class));
        assertThat(redisService.set("go:chat:down", "val", Duration.ofSeconds(30))).isFalse();

        when(stringRedisTemplate.execute(any(RedisCallback.class)))
                .thenThrow(new RedisConnectionFailureException("Connection refused"));
        assertThat(redisService.isAvailable()).isFalse();
    }

    @Test
    void roomMetadataCacheHitsCacheWhenPresentAndFallsBackToMongoWhenMissOrCorrupt() throws Exception {
        UUID roomId = UUID.randomUUID();
        String key = keyBuilder.roomMetadataKey(roomId);
        ChatRoomMetadataCacheSnapshot cached = new ChatRoomMetadataCacheSnapshot(
                roomId,
                ChatRoomType.GROUP,
                null,
                false,
                ChatRoomStatus.ACTIVE,
                "Cached Group",
                "From Redis",
                true,
                false,
                Instant.now(),
                Instant.now());

        when(valueOperations.get(key)).thenReturn(objectMapper.writeValueAsString(cached));
        Optional<ChatRoomMetadataCacheSnapshot> hit = cacheService.getOrLoad(roomId);
        assertThat(hit).isPresent();
        assertThat(hit.get().name()).isEqualTo("Cached Group");
        verifyNoInteractions(roomRepository);

        when(valueOperations.get(key)).thenReturn("{corrupt-json");
        ChatRoomDocument mongoRoom = new ChatRoomDocument();
        mongoRoom.setId(roomId);
        mongoRoom.setRoomType(ChatRoomType.GROUP);
        mongoRoom.setStatus(ChatRoomStatus.ACTIVE);
        mongoRoom.setName("Mongo Group");
        mongoRoom.setUpdatedAt(Instant.now());
        when(roomRepository.findById(roomId)).thenReturn(Optional.of(mongoRoom));

        Optional<ChatRoomMetadataCacheSnapshot> healed = cacheService.getOrLoad(roomId);
        assertThat(healed).isPresent();
        assertThat(healed.get().name()).isEqualTo("Mongo Group");
        verify(stringRedisTemplate).delete(key);
        verify(valueOperations).set(eq(key), anyString(), eq(Duration.ofSeconds(300)));
    }

    @Test
    void roomMetadataChangedEventInvalidatesCacheAndSkipsRedisWhenDisabled() {
        UUID roomId = UUID.randomUUID();
        String key = keyBuilder.roomMetadataKey(roomId);

        cacheService.onRoomMetadataChanged(new ChatRoomMetadataChangedEvent(roomId));
        verify(stringRedisTemplate).delete(key);
        verify(stringRedisTemplate).convertAndSend(keyBuilder.roomInvalidationChannel(), roomId.toString());

        redisProperties.getCache().setEnabled(false);
        UUID disabledRoomId = UUID.randomUUID();
        ChatRoomDocument doc = new ChatRoomDocument();
        doc.setId(disabledRoomId);
        doc.setRoomType(ChatRoomType.CHANNEL);
        doc.setStatus(ChatRoomStatus.ACTIVE);
        doc.setName("General");
        when(roomRepository.findById(disabledRoomId)).thenReturn(Optional.of(doc));

        Optional<ChatRoomMetadataCacheSnapshot> snapshot = cacheService.getOrLoad(disabledRoomId);
        assertThat(snapshot).isPresent();
        verify(valueOperations, never()).get(keyBuilder.roomMetadataKey(disabledRoomId));
    }
}
