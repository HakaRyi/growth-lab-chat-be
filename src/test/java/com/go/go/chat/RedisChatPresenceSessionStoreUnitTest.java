package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.chat.presence.ChatPresenceSessionStore.SessionTransition;
import com.go.go.chat.presence.RedisChatPresenceSessionStore;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

/** Unit tests verifying Redis ZSET/SET commands for multi-device Presence and TTL sweep. */
class RedisChatPresenceSessionStoreUnitTest {

    private StringRedisTemplate stringRedisTemplate;
    private ZSetOperations<String, String> zSetOperations;
    private SetOperations<String, String> setOperations;
    private RedisChatPresenceSessionStore redisStore;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        stringRedisTemplate = mock(StringRedisTemplate.class);
        zSetOperations = mock(ZSetOperations.class);
        setOperations = mock(SetOperations.class);
        when(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(stringRedisTemplate.opsForSet()).thenReturn(setOperations);
        redisStore = new RedisChatPresenceSessionStore(stringRedisTemplate);
    }

    @Test
    void recordHeartbeatTransitionsOnlineAndSetsTtlInRedis() {
        UUID accountId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-11T09:30:00Z");
        String expectedKey = "chat:presence:sessions:" + accountId;

        when(zSetOperations.zCard(expectedKey)).thenReturn(0L, 1L);

        SessionTransition transition =
                redisStore.recordHeartbeat(accountId, "stomp-1", now, Duration.ofSeconds(45));

        assertThat(transition.transitionedToOnline()).isTrue();
        assertThat(transition.activeSessionCount()).isEqualTo(1);
        verify(zSetOperations).removeRangeByScore(expectedKey, 0D, (double) now.toEpochMilli());
        verify(zSetOperations).add(expectedKey, "stomp-1", (double) now.plusSeconds(45).toEpochMilli());
        verify(stringRedisTemplate).expire(expectedKey, Duration.ofSeconds(75));
        verify(setOperations).add("chat:presence:online_accounts", accountId.toString());
    }

    @Test
    void removeSessionTransitionsOfflineOnlyWhenLastSessionRemoved() {
        UUID accountId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-11T09:31:00Z");
        String expectedKey = "chat:presence:sessions:" + accountId;

        when(setOperations.isMember("chat:presence:online_accounts", accountId.toString())).thenReturn(true);
        when(zSetOperations.remove(expectedKey, "stomp-1")).thenReturn(1L);
        when(zSetOperations.zCard(expectedKey)).thenReturn(1L);

        SessionTransition firstDisconnect = redisStore.removeSession(accountId, "stomp-1", now);
        assertThat(firstDisconnect.transitionedToOffline()).isFalse();
        assertThat(firstDisconnect.activeSessionCount()).isEqualTo(1);

        when(zSetOperations.remove(expectedKey, "stomp-2")).thenReturn(1L);
        when(zSetOperations.zCard(expectedKey)).thenReturn(0L);

        SessionTransition lastDisconnect = redisStore.removeSession(accountId, "stomp-2", now);
        assertThat(lastDisconnect.transitionedToOffline()).isTrue();
        assertThat(lastDisconnect.activeSessionCount()).isZero();
        verify(stringRedisTemplate).delete(expectedKey);
        verify(setOperations).remove("chat:presence:online_accounts", accountId.toString());
    }

    @Test
    void sweepExpiredAccountsRemovesEmptyAccountsFromOnlineSet() {
        UUID expiredAccountId = UUID.randomUUID();
        UUID activeAccountId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-11T09:32:00Z");

        when(setOperations.members("chat:presence:online_accounts"))
                .thenReturn(Set.of(expiredAccountId.toString(), activeAccountId.toString()));
        when(zSetOperations.zCard("chat:presence:sessions:" + expiredAccountId)).thenReturn(0L);
        when(zSetOperations.zCard("chat:presence:sessions:" + activeAccountId)).thenReturn(2L);

        Set<UUID> swept = redisStore.sweepExpiredAccounts(now);

        assertThat(swept).containsExactly(expiredAccountId);
        verify(zSetOperations).removeRangeByScore(eq("chat:presence:sessions:" + expiredAccountId), eq(0D), anyDouble());
        verify(stringRedisTemplate).delete("chat:presence:sessions:" + expiredAccountId);
        verify(setOperations).remove(any(), eq(expiredAccountId.toString()));
    }

    @Test
    void degradesGracefullyWithoutThrowingWhenRedisIsUnavailable() {
        UUID accountId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-11T09:35:00Z");

        when(zSetOperations.removeRangeByScore(any(), eq(0D), anyDouble()))
                .thenThrow(new RedisConnectionFailureException("Redis connection refused"));
        when(setOperations.members(any()))
                .thenThrow(new RedisConnectionFailureException("Redis connection refused"));

        assertThat(redisStore.recordHeartbeat(accountId, "stomp-err", now, Duration.ofSeconds(45)))
                .isEqualTo(new SessionTransition(false, false, 0));
        assertThat(redisStore.removeSession(accountId, "stomp-err", now))
                .isEqualTo(new SessionTransition(false, false, 0));
        assertThat(redisStore.countActiveSessions(accountId, now)).isZero();
        assertThat(redisStore.sweepExpiredAccounts(now)).isEmpty();
    }
}
