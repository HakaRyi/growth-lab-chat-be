package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatOutboxEventDocument;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Spring Data MongoDB repository for {@code outbox_events}. */
public interface ChatOutboxEventRepository
        extends MongoRepository<ChatOutboxEventDocument, UUID>, ChatOutboxEventRepositoryCustom {

    Optional<ChatOutboxEventDocument> findByEventId(String eventId);
}
