package com.go.go.chat.entities;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import com.go.go.chat.enums.ChatGroupInviteLinkStatus;
import java.time.Instant;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * MongoDB document representing a shareable Group Chat Invitation Link ({@code GOP-50 / US-CHAT-V2-12}).
 * Persists only {@code tokenHash} (SHA-256) and masked {@code tokenPrefix}; raw tokens are never stored.
 */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_GROUP_INVITE_LINKS)
public class ChatGroupInviteLinkDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID id;

    private UUID roomId;
    private UUID projectId;
    private String tokenHash;
    private String tokenPrefix;
    private UUID createdBy;
    private Instant createdAt;
    private Instant expiresAt;
    private Integer maxUses;
    private int usedCount = 0;
    private ChatGroupInviteLinkStatus status = ChatGroupInviteLinkStatus.ACTIVE;
    private Instant revokedAt;
    private UUID revokedBy;
}
