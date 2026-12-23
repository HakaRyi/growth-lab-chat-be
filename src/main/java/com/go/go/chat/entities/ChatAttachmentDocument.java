package com.go.go.chat.entities;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import com.go.go.chat.enums.ChatAttachmentMediaKind;
import com.go.go.chat.enums.ChatAttachmentStatus;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import java.time.Instant;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** MongoDB document tracking AWS S3 media attachments across DM, Group, and Channel Posts. */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS)
public class ChatAttachmentDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID id;

    private UUID roomId;

    private UUID projectId;

    private UUID uploaderAccountId;

    private String storageKey;

    private String originalFilename;

    private String contentType;

    private ChatAttachmentMediaKind mediaKind;

    private long sizeBytes;

    private ChatAttachmentStatus status;

    private ChatAttachmentTargetType targetType;

    private UUID targetId;

    private Instant createdAt;

    private Instant attachedAt;

    private Instant deletedAt;

    public boolean isAttached() {
        return status == ChatAttachmentStatus.ATTACHED;
    }
}
