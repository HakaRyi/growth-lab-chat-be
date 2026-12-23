package com.go.go.chat.service;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Shared Redis abstraction for the Chat Module ({@code GOP-62 AC-03, AC-05, AC-11}).
 * Feature services must use this abstraction instead of instantiating standalone Redis clients.
 */
public interface ChatRedisService {

    Optional<String> get(String key);

    List<String> multiGet(Collection<String> keys);

    boolean set(String key, String value, Duration ttl);

    boolean setIfAbsent(String key, String value, Duration ttl);

    boolean exists(String key);

    Optional<Duration> getTtl(String key);

    boolean delete(String key);

    boolean zAddWithTtl(String key, String member, double score, Duration ttl);

    boolean zRemove(String key, String... members);

    Set<String> zRangeActiveAndPrune(String key, double maxExpiredScore);

    /**
     * Atomically increments a counter key and ensures an expiration TTL is applied on creation.
     *
     * @return the updated counter value, or {@code -1L} when Redis is unavailable (fallback signal)
     */
    long incrementAtomic(String key, Duration ttl);

    boolean publish(String channel, String payload);

    boolean isAvailable();
}
