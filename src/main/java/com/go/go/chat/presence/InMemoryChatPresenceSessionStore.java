package com.go.go.chat.presence;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * In-memory multi-device session store active when Redis Presence is disabled (e.g. unit tests
 * or local setups without a Redis broker). Enforces identical TTL and multi-device semantics.
 */
@Component
@ConditionalOnProperty(
        prefix = "app.chat.presence.redis",
        name = "enabled",
        havingValue = "false",
        matchIfMissing = true)
public class InMemoryChatPresenceSessionStore implements ChatPresenceSessionStore {

    private final Map<UUID, Map<String, Instant>> activeSessionsByAccount = new ConcurrentHashMap<>();

    @Override
    public SessionTransition recordHeartbeat(UUID accountId, String sessionId, Instant now, Duration ttl) {
        if (accountId == null || sessionId == null || sessionId.isBlank()) {
            return new SessionTransition(false, false, 0);
        }
        Instant expiresAt = now.plus(ttl);
        boolean[] transitionedToOnline = {false};
        int[] activeCount = {0};

        activeSessionsByAccount.compute(accountId, (ignored, existingSessions) -> {
            Map<String, Instant> accountSessions =
                    existingSessions != null ? existingSessions : new ConcurrentHashMap<>();
            purgeExpired(accountSessions, now);
            boolean wasEmpty = accountSessions.isEmpty();
            accountSessions.put(sessionId, expiresAt);
            transitionedToOnline[0] = wasEmpty;
            activeCount[0] = accountSessions.size();
            return accountSessions;
        });

        return new SessionTransition(transitionedToOnline[0], false, activeCount[0]);
    }

    @Override
    public SessionTransition removeSession(UUID accountId, String sessionId, Instant now) {
        if (accountId == null || sessionId == null || sessionId.isBlank()) {
            return new SessionTransition(false, false, 0);
        }
        boolean[] transitionedToOffline = {false};
        int[] activeCount = {0};

        activeSessionsByAccount.computeIfPresent(accountId, (ignored, accountSessions) -> {
            purgeExpired(accountSessions, now);
            boolean removed = accountSessions.remove(sessionId) != null;
            activeCount[0] = accountSessions.size();
            if (accountSessions.isEmpty()) {
                if (removed) {
                    transitionedToOffline[0] = true;
                }
                return null;
            }
            return accountSessions;
        });

        return new SessionTransition(false, transitionedToOffline[0], activeCount[0]);
    }

    @Override
    public int countActiveSessions(UUID accountId, Instant now) {
        if (accountId == null) {
            return 0;
        }
        int[] activeCount = {0};
        activeSessionsByAccount.computeIfPresent(accountId, (ignored, accountSessions) -> {
            purgeExpired(accountSessions, now);
            activeCount[0] = accountSessions.size();
            return accountSessions.isEmpty() ? null : accountSessions;
        });
        return activeCount[0];
    }

    @Override
    public Set<UUID> sweepExpiredAccounts(Instant now) {
        Set<UUID> expiredAccounts = new HashSet<>();
        for (UUID accountId : Set.copyOf(activeSessionsByAccount.keySet())) {
            activeSessionsByAccount.computeIfPresent(accountId, (ignored, accountSessions) -> {
                purgeExpired(accountSessions, now);
                if (accountSessions.isEmpty()) {
                    expiredAccounts.add(accountId);
                    return null;
                }
                return accountSessions;
            });
        }
        return expiredAccounts;
    }

    private static void purgeExpired(Map<String, Instant> accountSessions, Instant now) {
        accountSessions.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
    }
}
