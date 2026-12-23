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
 * Creates the {@code chat_message_reactions} collection with strict {@code $jsonSchema} validation
 * and its 2 indexes for 1:1 DM &amp; Self-Chat message reactions.
 */
@Change(id = "chat-002-create-message-reactions", author = "khang", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0002__CreateMessageReactionsChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        String collection = ChatMongoSchemaDefinitions.COLLECTION_MESSAGE_REACTIONS;
        if (!mongoTemplate.collectionExists(collection)) {
            CollectionOptions options = CollectionOptions.empty()
                    .validator(Validator.document(ChatMongoSchemaDefinitions.messageReactionsValidator()))
                    .strictValidation()
                    .failOnValidationError();
            mongoTemplate.createCollection(collection, options);
        } else {
            Document command = new Document("collMod", collection)
                    .append("validator", ChatMongoSchemaDefinitions.messageReactionsValidator())
                    .append("validationLevel", "strict")
                    .append("validationAction", "error");
            mongoTemplate.getDb().runCommand(command);
        }

        mongoTemplate
                .indexOps(collection)
                .createIndex(new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_MESSAGE_REACTIONS_MSG_ACCOUNT)
                        .on("messageId", Direction.ASC)
                        .on("accountId", Direction.ASC)
                        .unique());

        mongoTemplate
                .indexOps(collection)
                .createIndex(new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_MESSAGE_REACTIONS_ROOM_MSG)
                        .on("roomId", Direction.ASC)
                        .on("messageId", Direction.ASC));
    }
}
