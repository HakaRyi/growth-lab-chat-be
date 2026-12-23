package com.go.go.chat.entities;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Isolated per-room sequence counter document so atomic {@code $inc} allocates
 * message {@code seq} numbers without contending with {@code chat_rooms} metadata updates.
 */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_ROOM_COUNTERS)
public class ChatRoomCounterDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID roomId;

    private long lastSeq;
}
