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

/** Tracks eventIds already handled by a consumer group so duplicate deliveries remain idempotent. */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_PROCESSED_EVENTS)
public class ProcessedEventDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID id;

    private String eventId;

    private String consumerGroup;

    private String eventType;

    private Instant processedAt;

    private Instant expiresAt;
}
