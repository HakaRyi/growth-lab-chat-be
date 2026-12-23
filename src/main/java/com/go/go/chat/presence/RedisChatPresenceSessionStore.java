package com.go.go.chat.presence;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Component;

/**
 * Redis-backed multi-device session store using sorted sets (score = expiration epoch ms)
 * and a tracked online-accounts set for scalable Heartbeat/TTL coordination.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.chat.presence.redis", name = "enabled", havingValue = "true")
@RequiredArgsConstructor
public class RedisChatPresenceSessionStore implements ChatPresenceSessionStore {

    static final String SESSIONS_KEY_PREFIX = "chat:presence:sessions:";
    static final String ONLINE_ACCOUNTS_KEY = "chat:presence:online_accounts";

    private final StringRedisTemplate stringRedisTemplate;

    @Override
    public SessionTransition recordHeartbeat(UUID accountId, String sessionId, Instant now, Duration ttl) {
        if (accountId == null || sessionId == null || sessionId.isBlank()) {
            return new SessionTransition(false, false, 0);
        }
        String sessionsKey = buildSessionsKey(accountId);
        long nowEpochMs = now.toEpochMilli();
        long expiresAtEpochMs = now.plus(ttl).toEpochMilli();

        try {
            ZSetOperations<String, String> zSetOps = stringRedisTemplate.opsForZSet();
            SetOperations<String, String> setOps = stringRedisTemplate.opsForSet();

            zSetOps.removeRangeByScore(sessionsKey, 0D, (double) nowEpochMs);
            Long activeBefore = zSetOps.zCard(sessionsKey);
            int previousCount = activeBefore != null ? activeBefore.intValue() : 0;

            zSetOps.add(sessionsKey, sessionId, (double) expiresAtEpochMs);
            stringRedisTemplate.expire(sessionsKey, ttl.plusSeconds(30));
            setOps.add(ONLINE_ACCOUNTS_KEY, accountId.toString());

            Long activeAfter = zSetOps.zCard(sessionsKey);
            int currentCount = activeAfter != null ? activeAfter.intValue() : 1;
            return new SessionTransition(previousCount == 0 && currentCount > 0, false, currentCount);
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during presence recordHeartbeat ({}): fallback no-op",
                    ex.getClass().getSimpleName());
            return new SessionTransition(false, false, 0);
        }
    }

    @Override
    public SessionTransition removeSession(UUID accountId, String sessionId, Instant now) {
        if (accountId == null || sessionId == null || sessionId.isBlank()) {
            return new SessionTransition(false, false, 0);
        }
        String sessionsKey = buildSessionsKey(accountId);
        long nowEpochMs = now.toEpochMilli();

        try {
            ZSetOperations<String, String> zSetOps = stringRedisTemplate.opsForZSet();
            SetOperations<String, String> setOps = stringRedisTemplate.opsForSet();

            zSetOps.removeRangeByScore(sessionsKey, 0D, (double) nowEpochMs);
            Long removed = zSetOps.remove(sessionsKey, sessionId);
            Long remaining = zSetOps.zCard(sessionsKey);
            int remainingCount = remaining != null ? remaining.intValue() : 0;

            boolean wasTrackedOnline = Boolean.TRUE.equals(setOps.isMember(ONLINE_ACCOUNTS_KEY, accountId.toString()));
            boolean transitionedToOffline = false;
            if (remainingCount == 0) {
                stringRedisTemplate.delete(sessionsKey);
                Long removedFromOnline = setOps.remove(ONLINE_ACCOUNTS_KEY, accountId.toString());
                transitionedToOffline =
                        wasTrackedOnline || (removed != null && removed > 0) || (removedFromOnline != null && removedFromOnline > 0);
            }
            return new SessionTransition(false, transitionedToOffline, remainingCount);
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during presence removeSession ({}): fallback no-op",
                    ex.getClass().getSimpleName());
            return new SessionTransition(false, false, 0);
        }
    }

    @Override
    public int countActiveSessions(UUID accountId, Instant now) {
        if (accountId == null) {
            return 0;
        }
        String sessionsKey = buildSessionsKey(accountId);
        long nowEpochMs = now.toEpochMilli();

        try {
            ZSetOperations<String, String> zSetOps = stringRedisTemplate.opsForZSet();
            zSetOps.removeRangeByScore(sessionsKey, 0D, (double) nowEpochMs);
            Long count = zSetOps.zCard(sessionsKey);
            int activeCount = count != null ? count.intValue() : 0;
            if (activeCount == 0) {
                stringRedisTemplate.opsForSet().remove(ONLINE_ACCOUNTS_KEY, accountId.toString());
            }
            return activeCount;
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during presence countActiveSessions ({}): returning 0",
                    ex.getClass().getSimpleName());
            return 0;
        }
    }

    @Override
    public Set<UUID> sweepExpiredAccounts(Instant now) {
        try {
            SetOperations<String, String> setOps = stringRedisTemplate.opsForSet();
            ZSetOperations<String, String> zSetOps = stringRedisTemplate.opsForZSet();
            Set<String> trackedAccountIds = setOps.members(ONLINE_ACCOUNTS_KEY);
            if (trackedAccountIds == null || trackedAccountIds.isEmpty()) {
                return Set.of();
            }

            long nowEpochMs = now.toEpochMilli();
            Set<UUID> expiredAccounts = new HashSet<>();
            for (String rawAccountId : trackedAccountIds) {
                UUID accountId;
                try {
                    accountId = UUID.fromString(rawAccountId);
                } catch (IllegalArgumentException ex) {
                    setOps.remove(ONLINE_ACCOUNTS_KEY, rawAccountId);
                    continue;
                }
                String sessionsKey = buildSessionsKey(accountId);
                zSetOps.removeRangeByScore(sessionsKey, 0D, (double) nowEpochMs);
                Long remaining = zSetOps.zCard(sessionsKey);
                if (remaining == null || remaining == 0) {
                    stringRedisTemplate.delete(sessionsKey);
                    setOps.remove(ONLINE_ACCOUNTS_KEY, rawAccountId);
                    expiredAccounts.add(accountId);
                }
            }
            return expiredAccounts;
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during presence sweepExpiredAccounts ({}): skipping sweep",
                    ex.getClass().getSimpleName());
            return Set.of();
        }
    }

    static String buildSessionsKey(UUID accountId) {
        return SESSIONS_KEY_PREFIX + accountId;
    }
}
