package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.CollectionOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;
import org.springframework.data.mongodb.core.validation.Validator;

/**
 * Creates the {@code outbox_events} collection with strict {@code $jsonSchema} validation
 * and indexes supporting transactional outbox deduplication and pending batch polling ({@code US-CHAT-V2-22}).
 */
@Change(id = "chat-013-create-outbox-events", author = "gia", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0013__CreateOutboxEventsChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        if (!mongoTemplate.collectionExists(ChatMongoSchemaDefinitions.COLLECTION_OUTBOX_EVENTS)) {
            CollectionOptions options = CollectionOptions.empty()
                    .validator(Validator.document(ChatMongoSchemaDefinitions.outboxEventsValidator()))
                    .strictValidation()
                    .failOnValidationError();
            mongoTemplate.createCollection(ChatMongoSchemaDefinitions.COLLECTION_OUTBOX_EVENTS, options);
        }

        mongoTemplate
                .indexOps(ChatMongoSchemaDefinitions.COLLECTION_OUTBOX_EVENTS)
                .createIndex(new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_OUTBOX_EVENTS_EVENT_ID)
                        .on("eventId", Direction.ASC)
                        .unique());

        mongoTemplate
                .indexOps(ChatMongoSchemaDefinitions.COLLECTION_OUTBOX_EVENTS)
                .createIndex(new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_OUTBOX_EVENTS_PENDING_NEXT)
                        .on("status", Direction.ASC)
                        .on("nextAttemptAt", Direction.ASC)
                        .partial(PartialIndexFilter.of(
                                ChatMongoSchemaDefinitions.outboxEventsPendingPartialFilter())));
    }
}
