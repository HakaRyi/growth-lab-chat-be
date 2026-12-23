package com.go.go.chat.entities;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import com.go.go.chat.enums.ChatSystemEventType;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** MongoDB document representing an immutable-sequence DM or Group chat message. */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_MESSAGES)
public class ChatMessageDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID id;

    private UUID roomId;

    private UUID projectId;

    private UUID senderAccountId;

    private long seq;

    private UUID clientMessageId;

    private String content;

    private UUID sharedPostId;

    private UUID replyToMessageId;

    private Instant editedAt;

    private Instant revokedAt;

    private UUID revokedBy;

    private ChatSystemEventType systemEventType;

    private UUID systemTargetAccountId;

    private Set<UUID> hiddenByAccountIds;

    private List<UUID> attachmentIds;

    private ChatMessageGif gif;

    private List<UUID> mentionedAccountIds;

    private boolean mentionAll;

    private Instant pinnedAt;

    private UUID pinnedBy;

    private Instant createdAt;

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isPinned() {
        return pinnedAt != null;
    }

    public boolean isSystemMessage() {
        return systemEventType != null;
    }

    public boolean isHiddenFor(UUID accountId) {
        return accountId != null
                && hiddenByAccountIds != null
                && hiddenByAccountIds.contains(accountId);
    }
}
