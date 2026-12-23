package com.go.go.chat.entities;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import com.go.go.chat.enums.ChatPostReactionType;
import java.time.Instant;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** MongoDB document representing a member's reaction to a Channel post. */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POST_REACTIONS)
public class ChatChannelPostReactionDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID id;

    private UUID postId;

    private UUID channelId;

    private UUID projectId;

    private UUID accountId;

    private ChatPostReactionType reactionType;

    private Instant createdAt;

    private Instant updatedAt;
}
