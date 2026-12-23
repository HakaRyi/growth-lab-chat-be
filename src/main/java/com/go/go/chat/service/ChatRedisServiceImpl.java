package com.go.go.chat.service;

import com.go.go.chat.config.ChatMetrics;
import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

/**
 * Default {@link StringRedisTemplate}-backed implementation of {@link ChatRedisService}.
 *
 * <p>Every Redis interaction catches {@link DataAccessException} cleanly and fails safely
 * without logging credentials or propagating broker outages as HTTP 500s.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatRedisServiceImpl implements ChatRedisService {

    private static final DefaultRedisScript<Long> ATOMIC_INCR_WITH_TTL_SCRIPT = new DefaultRedisScript<>(
            "local val = redis.call('INCR', KEYS[1]); "
                    + "if val == 1 or redis.call('PTTL', KEYS[1]) < 0 then "
                    + "  redis.call('PEXPIRE', KEYS[1], ARGV[1]); "
                    + "end; "
                    + "return val;",
            Long.class);

    private final StringRedisTemplate stringRedisTemplate;
    private final ChatMetrics chatMetrics;

    @Override
    public Optional<String> get(String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(stringRedisTemplate.opsForValue().get(key));
        } catch (DataAccessException ex) {
            recordFailure("get", key, ex);
            return Optional.empty();
        }
    }

    @Override
    public List<String> multiGet(Collection<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return List.of();
        }
        try {
            List<String> values = stringRedisTemplate.opsForValue().multiGet(keys);
            return values != null ? values : Collections.emptyList();
        } catch (DataAccessException ex) {
            recordFailure("multi_get", "batch:" + keys.size(), ex);
            return List.of();
        }
    }

    @Override
    public boolean set(String key, String value, Duration ttl) {
        if (key == null || key.isBlank() || value == null || ttl == null || ttl.isNegative() || ttl.isZero()) {
            return false;
        }
        try {
            stringRedisTemplate.opsForValue().set(key, value, ttl);
            return true;
        } catch (DataAccessException ex) {
            recordFailure("set", key, ex);
            return false;
        }
    }

    @Override
    public boolean setIfAbsent(String key, String value, Duration ttl) {
        if (key == null || key.isBlank() || value == null || ttl == null || ttl.isNegative() || ttl.isZero()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(stringRedisTemplate.opsForValue().setIfAbsent(key, value, ttl));
        } catch (DataAccessException ex) {
            recordFailure("set_if_absent", key, ex);
            return false;
        }
    }

    @Override
    public boolean exists(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(stringRedisTemplate.hasKey(key));
        } catch (DataAccessException ex) {
            recordFailure("exists", key, ex);
            return false;
        }
    }

    @Override
    public Optional<Duration> getTtl(String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        try {
            Long remainingMs = stringRedisTemplate.getExpire(key, TimeUnit.MILLISECONDS);
            if (remainingMs == null || remainingMs <= 0L) {
                return Optional.empty();
            }
            return Optional.of(Duration.ofMillis(remainingMs));
        } catch (DataAccessException ex) {
            recordFailure("get_ttl", key, ex);
            return Optional.empty();
        }
    }

    @Override
    public boolean delete(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(stringRedisTemplate.delete(key));
        } catch (DataAccessException ex) {
            recordFailure("delete", key, ex);
            return false;
        }
    }

    @Override
    public boolean zAddWithTtl(String key, String member, double score, Duration ttl) {
        if (key == null || key.isBlank() || member == null || member.isBlank()
                || ttl == null || ttl.isNegative() || ttl.isZero()) {
            return false;
        }
        try {
            stringRedisTemplate.opsForZSet().add(key, member, score);
            stringRedisTemplate.expire(key, ttl);
            return true;
        } catch (DataAccessException ex) {
            recordFailure("zadd_with_ttl", key, ex);
            return false;
        }
    }

    @Override
    public boolean zRemove(String key, String... members) {
        if (key == null || key.isBlank() || members == null || members.length == 0) {
            return false;
        }
        try {
            stringRedisTemplate.opsForZSet().remove(key, (Object[]) members);
            return true;
        } catch (DataAccessException ex) {
            recordFailure("zremove", key, ex);
            return false;
        }
    }

    @Override
    public Set<String> zRangeActiveAndPrune(String key, double maxExpiredScore) {
        if (key == null || key.isBlank()) {
            return Set.of();
        }
        try {
            stringRedisTemplate.opsForZSet().removeRangeByScore(key, 0d, maxExpiredScore);
            Set<String> members = stringRedisTemplate.opsForZSet().range(key, 0L, -1L);
            return members == null || members.isEmpty() ? Set.of() : new LinkedHashSet<>(members);
        } catch (DataAccessException ex) {
            recordFailure("zrange_prune", key, ex);
            return Set.of();
        }
    }

    @Override
    public long incrementAtomic(String key, Duration ttl) {
        if (key == null || key.isBlank() || ttl == null || ttl.isNegative() || ttl.isZero()) {
            return -1L;
        }
        try {
            Long updated = stringRedisTemplate.execute(
                    ATOMIC_INCR_WITH_TTL_SCRIPT,
                    List.of(key),
                    String.valueOf(Math.max(1L, ttl.toMillis())));
            return updated != null ? updated : -1L;
        } catch (DataAccessException ex) {
            recordFailure("increment_atomic", key, ex);
            return -1L;
        }
    }

    @Override
    public boolean publish(String channel, String payload) {
        if (channel == null || channel.isBlank() || payload == null) {
            return false;
        }
        try {
            stringRedisTemplate.convertAndSend(channel, payload);
            return true;
        } catch (DataAccessException ex) {
            recordFailure("publish", channel, ex);
            return false;
        }
    }

    @Override
    public boolean isAvailable() {
        try {
            String pong = stringRedisTemplate.execute((RedisCallback<String>) connection -> connection.ping());
            return "PONG".equalsIgnoreCase(pong);
        } catch (DataAccessException ex) {
            recordFailure("ping", "health", ex);
            return false;
        }
    }

    private void recordFailure(String operation, String key, DataAccessException ex) {
        chatMetrics.incrementRedisFallbackError(operation);
        log.warn("Redis {} unavailable for target='{}' ({}): fallback active",
                operation, key, ex.getClass().getSimpleName());
    }
}
