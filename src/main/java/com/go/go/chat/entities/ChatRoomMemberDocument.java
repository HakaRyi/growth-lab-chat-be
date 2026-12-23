package com.go.go.chat.entities;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import java.time.Instant;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** MongoDB document storing per-room membership, approval state, and read watermark. */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_ROOM_MEMBERS)
public class ChatRoomMemberDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID id;

    private UUID roomId;

    private UUID projectId;

    private UUID accountId;

    private ChatRoomRole roomRole;

    private ChatMemberStatus status;

    private UUID addedBy;

    private UUID approvedBy;

    private long lastReadSeq;

    private Long visibleFromSeq;

    private boolean muted;

    private Instant joinedAt;

    private Instant removedAt;

    private UUID removedBy;

    public long computeUnreadCount(long roomLastSeq) {
        return Math.max(0L, roomLastSeq - this.lastReadSeq);
    }
}
