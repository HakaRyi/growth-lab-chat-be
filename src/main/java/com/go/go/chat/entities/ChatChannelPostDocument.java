package com.go.go.chat.entities;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import com.go.go.chat.contract.ChatPostCategory;
import com.go.go.chat.enums.ChatChannelPostStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** MongoDB document representing a bulletin post (or shared post) inside a Project Channel. */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS)
public class ChatChannelPostDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID id;

    private UUID channelId;

    private UUID projectId;

    private UUID authorAccountId;

    private UUID clientPostId;

    private String title;

    private ChatPostCategory postCategory;

    private String content;

    private String contentHtml;

    private UUID sharedPostId;

    private List<UUID> attachmentIds;

    private List<UUID> mentionedAccountIds;

    private boolean mentionAll;

    private Instant pinnedAt;

    private UUID pinnedBy;

    private Instant editedAt;

    private Instant deletedAt;

    private UUID deletedBy;

    private Instant createdAt;

    private ChatChannelPostStatus publicationStatus = ChatChannelPostStatus.PUBLISHED;

    private Instant scheduledAt;

    private String scheduleTimezone;

    private Instant publishedAt;

    private Instant publishLeaseExpiresAt;

    private Instant nextPublishAttemptAt;

    private int publishRetryCount;

    private String publishFailureReason;

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public boolean isPinned() {
        return pinnedAt != null;
    }

    public ChatChannelPostStatus effectivePublicationStatus() {
        return publicationStatus == null ? ChatChannelPostStatus.PUBLISHED : publicationStatus;
    }

    public boolean isPublished() {
        return effectivePublicationStatus() == ChatChannelPostStatus.PUBLISHED;
    }
}
