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
 * Creates the {@code chat_attachments} collection with strict {@code $jsonSchema} validation
 * and its 3 indexes (including the partial index for 24h PENDING orphan cleanup).
 */
@Change(id = "chat-006-create-chat-attachments", author = "gia", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0006__CreateChatAttachmentsChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        if (!mongoTemplate.collectionExists(ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS)) {
            CollectionOptions options = CollectionOptions.empty()
                    .validator(Validator.document(ChatMongoSchemaDefinitions.attachmentsValidator()))
                    .strictValidation()
                    .failOnValidationError();
            mongoTemplate.createCollection(ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS, options);
        }

        mongoTemplate
                .indexOps(ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS)
                .createIndex(new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_ATTACHMENTS_STORAGE_KEY)
                        .on("storageKey", Direction.ASC)
                        .unique());

        mongoTemplate
                .indexOps(ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS)
                .createIndex(new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_ATTACHMENTS_PENDING_CREATED_AT)
                        .on("createdAt", Direction.ASC)
                        .partial(PartialIndexFilter.of(
                                ChatMongoSchemaDefinitions.attachmentsPendingPartialFilter())));

        mongoTemplate
                .indexOps(ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS)
                .createIndex(new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_ATTACHMENTS_TARGET)
                        .on("targetType", Direction.ASC)
                        .on("targetId", Direction.ASC));
    }
}
