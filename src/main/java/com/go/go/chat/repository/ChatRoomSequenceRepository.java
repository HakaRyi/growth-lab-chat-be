package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Custom MongoDB data-access contract for atomic single-document {@code $inc}, {@code $max},
 * {@code $set}, and {@code $addToSet} operations plus targeted visibility queries across chat collections.
 */
public interface ChatRoomSequenceRepository {

    /** Atomically allocates the next strictly increasing sequence number ({@code >= 1}) for a room. */
    long nextSequence(UUID roomId);

    /** Advances {@code chat_rooms.lastSeq} monotonically without overwriting a higher concurrent sequence. */
    void advanceRoomLastSeq(UUID roomId, long seq, Instant updatedAt);

    /** Advances an active member's read watermark monotonically via MongoDB {@code $max}. */
    Optional<ChatRoomMemberDocument> advanceMemberLastReadSeq(UUID roomId, UUID accountId, long targetSeq);

    /** Updates {@code chat_rooms.lastActivity} only when {@code seq} is still the room's latest sequence. */
    void recordLastActivityForSeq(UUID roomId, long seq, ChatRoomDocument.LastActivity activity);

    /** Updates {@code chat_rooms.lastActivity.kind} and {@code previewText} if {@code sourceId} matches. */
    void updateLastActivityFields(UUID roomId, UUID sourceId, String resolvedKind, String previewText);

    /** Atomically marks a message as hidden strictly for {@code callerAccountId} via MongoDB {@code $addToSet}. */
    void hideMessageForAccount(UUID roomId, UUID messageId, UUID callerAccountId);

    /** Returns the subset of {@code messageIds} that have been hidden by {@code callerAccountId}. */
    Set<UUID> findHiddenMessageIds(Collection<UUID> messageIds, UUID callerAccountId);

    /** Finds the latest non-system message in {@code roomId} visible to {@code callerAccountId}. */
    Optional<ChatMessageDocument> findLatestVisibleMessage(
            UUID roomId, Long visibleFromSeq, UUID callerAccountId);

    /** Searches active non-system visible messages with optional keyword, sender, and date range filters. */
    List<ChatMessageDocument> searchFilteredVisibleMessages(
            UUID roomId,
            long visibleFromSeq,
            String escapedRegex,
            UUID senderAccountId,
            Instant from,
            Instant to,
            UUID callerAccountId,
            int limit);
}
