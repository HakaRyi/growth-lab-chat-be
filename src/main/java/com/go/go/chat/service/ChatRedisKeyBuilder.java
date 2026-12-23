package com.go.go.chat.service;

import com.go.go.chat.config.ChatRedisProperties;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Defines consistent, sanitized Redis key and Pub/Sub channel names under the configured
 * namespace prefix ({@code <prefix>:<domain>:<resource>:<identifier>}) per {@code GOP-62 AC-04}.
 */
@Component
@RequiredArgsConstructor
public class ChatRedisKeyBuilder {

    private static final Pattern SAFE_SEGMENT = Pattern.compile("^[a-zA-Z0-9._-]+$");

    private final ChatRedisProperties redisProperties;

    public String namespacePrefix() {
        String configured = redisProperties.getKeyPrefix();
        if (configured == null || configured.isBlank()) {
            return "go:chat";
        }
        return configured.trim();
    }

    public String roomMetadataKey(UUID roomId) {
        if (roomId == null) {
            throw new IllegalArgumentException("roomId must not be null");
        }
        return key("cache", "room", roomId.toString());
    }

    public String roomInvalidationChannel() {
        return key("cache", "invalidation", "room");
    }

    public String counterKey(String domain, String identifier) {
        return key("counter", domain, identifier);
    }

    public String rateLimitKey(String action, UUID accountId) {
        if (accountId == null) {
            throw new IllegalArgumentException("accountId must not be null");
        }
        return key("ratelimit", action, accountId.toString());
    }

    public String inviteRateLimitKey(String action, UUID accountId, long windowBucket) {
        if (accountId == null) {
            throw new IllegalArgumentException("accountId must not be null");
        }
        return key("ratelimit", "invite-" + sanitizeSegment(action, "action"), accountId + "." + windowBucket);
    }

    public String rateLimitWindowKey(String action, UUID accountId, long windowBucket) {
        if (accountId == null) {
            throw new IllegalArgumentException("accountId must not be null");
        }
        return key("ratelimit", sanitizeSegment(action, "action"), accountId + "." + windowBucket);
    }

    public String wsSessionKey(String sessionId) {
        return key("ws", "session", sessionId);
    }

    public String wsAccountSessionsKey(UUID accountId) {
        if (accountId == null) {
            throw new IllegalArgumentException("accountId must not be null");
        }
        return key("ws", "account", accountId.toString());
    }

    public String wsRoomBroadcastChannel() {
        return key("ws", "pubsub", "room-events");
    }

    public String wsUserBroadcastChannel() {
        return key("ws", "pubsub", "user-events");
    }

    public String wsRevokeChannel() {
        return key("ws", "pubsub", "access-revoked");
    }

    public String typingRoomKey(UUID roomId) {
        if (roomId == null) {
            throw new IllegalArgumentException("roomId must not be null");
        }
        return key("typing", "room", roomId.toString());
    }

    public String typingStateKey(UUID roomId, UUID accountId) {
        if (roomId == null || accountId == null) {
            throw new IllegalArgumentException("roomId and accountId must not be null");
        }
        return key("typing", "state", roomId + "." + accountId);
    }

    public String typingAccountRoomsKey(UUID accountId) {
        if (accountId == null) {
            throw new IllegalArgumentException("accountId must not be null");
        }
        return key("typing", "account", accountId.toString());
    }

    public String key(String domain, String resource, String identifier) {
        return namespacePrefix()
                + ":"
                + sanitizeSegment(domain, "domain").toLowerCase(Locale.ROOT)
                + ":"
                + sanitizeSegment(resource, "resource").toLowerCase(Locale.ROOT)
                + ":"
                + sanitizeSegment(identifier, "identifier");
    }

    private static String sanitizeSegment(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        String trimmed = raw.trim();
        if (!SAFE_SEGMENT.matcher(trimmed).matches()) {
            throw new IllegalArgumentException(
                    fieldName + " contains unsupported characters for a Redis key segment");
        }
        return trimmed;
    }
}
