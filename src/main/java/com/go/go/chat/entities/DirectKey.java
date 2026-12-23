package com.go.go.chat.entities;

import java.util.Optional;
import java.util.UUID;

/**
 * Immutable Value Object representing the canonical lookup key for a 1:1 DM or Self-Chat room.
 *
 * <p>Format:
 * <ul>
 *   <li>Self-Chat: {@code self:<accountUuid>}</li>
 *   <li>1:1 DM: {@code <minAccountUuid>:<maxAccountUuid>} (lexicographically ordered)</li>
 * </ul>
 */
public record DirectKey(String value) {

    private static final String SELF_PREFIX = "self:";

    public DirectKey {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("DirectKey value must not be blank");
        }
    }

    /** Creates a canonical {@link DirectKey} for two accounts (or a Self-Chat key when equal). */
    public static DirectKey of(UUID firstAccountId, UUID secondAccountId) {
        if (firstAccountId == null || secondAccountId == null) {
            throw new IllegalArgumentException("Both account IDs are required to build a directKey");
        }
        if (firstAccountId.equals(secondAccountId)) {
            return new DirectKey(SELF_PREFIX + firstAccountId);
        }
        String first = firstAccountId.toString();
        String second = secondAccountId.toString();
        String canonical = first.compareTo(second) <= 0 ? first + ":" + second : second + ":" + first;
        return new DirectKey(canonical);
    }

    /** Safely parses a persisted {@code directKey} string into a validated {@link DirectKey}. */
    public static Optional<DirectKey> parse(String rawDirectKey) {
        if (rawDirectKey == null || rawDirectKey.isBlank()) {
            return Optional.empty();
        }
        if (rawDirectKey.startsWith(SELF_PREFIX)) {
            String rawUuid = rawDirectKey.substring(SELF_PREFIX.length());
            if (tryParseUuid(rawUuid) == null) {
                return Optional.empty();
            }
            return Optional.of(new DirectKey(rawDirectKey));
        }
        String[] parts = rawDirectKey.split(":", -1);
        if (parts.length != 2) {
            return Optional.empty();
        }
        UUID first = tryParseUuid(parts[0]);
        UUID second = tryParseUuid(parts[1]);
        if (first == null || second == null || first.equals(second)) {
            return Optional.empty();
        }
        return Optional.of(new DirectKey(rawDirectKey));
    }

    /** Returns {@code true} when this key represents a Self-Chat (Saved Messages) room. */
    public boolean isSelfChat() {
        return value.startsWith(SELF_PREFIX);
    }

    /**
     * Resolves the peer account ID for the given participant in a 1:1 DM room,
     * or empty for Self-Chat or when the given account is not part of this key.
     */
    public Optional<UUID> peerOf(UUID accountId) {
        if (accountId == null || isSelfChat()) {
            return Optional.empty();
        }
        String[] parts = value.split(":", -1);
        if (parts.length != 2) {
            return Optional.empty();
        }
        UUID first = tryParseUuid(parts[0]);
        UUID second = tryParseUuid(parts[1]);
        if (first == null || second == null) {
            return Optional.empty();
        }
        if (first.equals(accountId) && !second.equals(accountId)) {
            return Optional.of(second);
        }
        if (second.equals(accountId) && !first.equals(accountId)) {
            return Optional.of(first);
        }
        return Optional.empty();
    }

    private static UUID tryParseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
