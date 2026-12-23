package com.go.go.chat.presence;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Abstracts active multi-device session tracking with Heartbeat/TTL expiration
 * so Presence can run on Redis in production or in-memory during isolated tests.
 */
public interface ChatPresenceSessionStore {

    record SessionTransition(
            boolean transitionedToOnline,
            boolean transitionedToOffline,
            int activeSessionCount) {
    }

    SessionTransition recordHeartbeat(UUID accountId, String sessionId, Instant now, Duration ttl);

    SessionTransition removeSession(UUID accountId, String sessionId, Instant now);

    int countActiveSessions(UUID accountId, Instant now);

    Set<UUID> sweepExpiredAccounts(Instant now);
}
