package com.go.go.chat.entities;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** MongoDB document representing a DM, Group Chat, or Project Channel room. */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_ROOMS)
public class ChatRoomDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID id;

    private ChatRoomType roomType;

    private UUID projectId;

    private boolean isDefault;

    private ChatRoomStatus status = ChatRoomStatus.ACTIVE;

    private String name;

    private String nameKey;

    private String description;

    private UUID avatarAttachmentId;

    private String avatarUrl;

    private String directKey;

    private boolean requireApproval;

    private long lastSeq;

    private String idempotencyKey;

    private UUID createdBy;

    private Instant archivedAt;

    private UUID archivedBy;

    private Instant createdAt;

    private Instant updatedAt;

    private LastActivity lastActivity;

    private ChatRoomAppearance appearance;

    /** Denormalized snapshot of the latest message or channel post for room list previews. */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class LastActivity {
        private UUID sourceId;
        private String kind;
        private UUID senderAccountId;
        private String previewText;
        private Instant occurredAt;
    }

    /**
     * Builds the canonical DM lookup key for two accounts, or {@code self:<uuid>}
     * when both IDs represent self-chat.
     */
    public static String buildDirectKey(UUID firstAccountId, UUID secondAccountId) {
        return DirectKey.of(firstAccountId, secondAccountId).value();
    }

    /** Parses the persisted {@code directKey} into a {@link DirectKey} Value Object if present and valid. */
    public Optional<DirectKey> parsedDirectKey() {
        return DirectKey.parse(directKey);
    }

    /** Normalizes a Channel name for case-insensitive uniqueness checks within a Project. */
    public static String normalizeNameKey(String rawName) {
        if (rawName == null || rawName.trim().isEmpty()) {
            throw new IllegalArgumentException("Channel name must not be blank");
        }
        return rawName.trim().toLowerCase(Locale.ROOT);
    }

    public boolean isArchived() {
        return status == ChatRoomStatus.ARCHIVED || archivedAt != null;
    }
}
