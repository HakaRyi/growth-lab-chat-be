package com.go.go.chat.entities;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import com.go.go.chat.enums.ChatPostReactionType;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** MongoDB document representing a comment on a Channel post. */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POST_COMMENTS)
public class ChatChannelPostCommentDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID id;

    private UUID postId;

    private UUID channelId;

    private UUID projectId;

    private UUID authorAccountId;

    private UUID clientCommentId;

    private String content;

    private UUID parentCommentId;

    private UUID replyToCommentId;

    private UUID replyToAccountId;

    private List<UUID> attachmentIds;

    private Map<String, ChatPostReactionType> reactions;

    private Instant editedAt;

    private Instant deletedAt;

    private UUID deletedBy;

    private Instant createdAt;

    public boolean isDeleted() {
        return deletedAt != null;
    }
}
