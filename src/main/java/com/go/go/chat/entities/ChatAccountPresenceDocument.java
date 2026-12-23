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

/** Persistent Presence privacy preference and last-seen timestamp per account (US-CHAT-V2-08). */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_ACCOUNT_PRESENCE)
public class ChatAccountPresenceDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID accountId;

    private boolean hidden;

    private Instant lastSeenAt;

    private Instant updatedAt;
}
