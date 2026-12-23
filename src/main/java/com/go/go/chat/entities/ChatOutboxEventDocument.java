package com.go.go.chat.entities;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import com.go.go.chat.enums.ChatOutboxStatus;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * MongoDB document representing a pending/published RabbitMQ domain event written inside
 * the same MongoDB transaction as its domain mutation ({@code US-CHAT-V2-22}).
 */
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@Document(collection = ChatMongoSchemaDefinitions.COLLECTION_OUTBOX_EVENTS)
public class ChatOutboxEventDocument {

    @Id
    @EqualsAndHashCode.Include
    private UUID id;

    private String eventId;

    private String exchange;

    private String routingKey;

    private String eventType;

    private String aggregateType;

    private String aggregateId;

    private String version;

    private String correlationId;

    private Map<String, Object> payload;

    private Instant occurredAt;

    private ChatOutboxStatus status;

    private int retryCount;

    private Instant nextAttemptAt;

    private Instant leaseExpiresAt;

    private String lastError;

    private Instant createdAt;

    private Instant publishedAt;
}
