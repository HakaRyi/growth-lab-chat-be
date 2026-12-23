package com.go.go.chat.entities;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import java.time.Instant;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** MongoDB document representing a participant's reaction to a chat message. */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_MESSAGE_REACTIONS)
public class ChatMessageReactionDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID id;

    private UUID roomId;

    private UUID messageId;

    private UUID accountId;

    private String reactionType;

    private Instant createdAt;

    private Instant updatedAt;
}
