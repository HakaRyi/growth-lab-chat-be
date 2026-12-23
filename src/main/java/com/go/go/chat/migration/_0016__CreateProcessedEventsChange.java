package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.CollectionOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.validation.Validator;

/**
 * Creates {@code processed_events} collection with strict {@code $jsonSchema} validator
 * and mandatory unique + TTL indexes for idempotent RabbitMQ consumers (US-CHAT-V2-23).
 */
@Change(id = "chat-016-create-processed-events", author = "khang", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0016__CreateProcessedEventsChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        ensureCollection(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_PROCESSED_EVENTS,
                ChatMongoSchemaDefinitions.processedEventsValidator());

        mongoTemplate
                .indexOps(ChatMongoSchemaDefinitions.COLLECTION_PROCESSED_EVENTS)
                .createIndex(new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_PROCESSED_EVENT_ID_CONSUMER)
                        .on("eventId", Direction.ASC)
                        .on("consumerGroup", Direction.ASC)
                        .unique());
        mongoTemplate
                .indexOps(ChatMongoSchemaDefinitions.COLLECTION_PROCESSED_EVENTS)
                .createIndex(new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_PROCESSED_EXPIRES_AT)
                        .on("expiresAt", Direction.ASC)
                        .expire(0));
    }

    private void ensureCollection(MongoTemplate mongoTemplate, String collectionName, Document validatorDocument) {
        if (!mongoTemplate.collectionExists(collectionName)) {
            CollectionOptions collectionOptions = CollectionOptions.empty()
                    .validator(Validator.document(validatorDocument))
                    .strictValidation()
                    .failOnValidationError();
            mongoTemplate.createCollection(collectionName, collectionOptions);
            return;
        }
        Document updateCommand = new Document("collMod", collectionName)
                .append("validator", validatorDocument)
                .append("validationLevel", "strict")
                .append("validationAction", "error");
        mongoTemplate.getDb().runCommand(updateCommand);
    }
}
