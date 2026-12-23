package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatChannelPostDocument;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Atomic claim operations for scheduled and manual Channel post publication ({@code US-CHAT-V2-19}). */
public interface ChatChannelPostRepositoryCustom {

    Optional<ChatChannelPostDocument> claimNextDueScheduledPost(Instant now, Instant leaseUntil);

    Optional<ChatChannelPostDocument> claimPostForManualPublish(
            UUID channelId, UUID postId, UUID authorAccountId, Instant leaseUntil);
}
