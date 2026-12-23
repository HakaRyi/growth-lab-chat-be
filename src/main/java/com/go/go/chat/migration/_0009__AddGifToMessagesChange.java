package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Updates {@code $jsonSchema} validators on {@code chat_rooms} and {@code chat_messages}
 * to support standalone GIPHY {@code gif} message payloads and {@code GIF} room lastActivity kind.
 */
@Change(id = "chat-009-add-gif-to-messages", author = "khang", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0009__AddGifToMessagesChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        updateValidator(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOMS,
                ChatMongoSchemaDefinitions.roomsValidator());
        updateValidator(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_MESSAGES,
                ChatMongoSchemaDefinitions.messagesValidator());
    }

    private void updateValidator(MongoTemplate mongoTemplate, String collection, Document validator) {
        if (!mongoTemplate.collectionExists(collection)) {
            return;
        }
        Document command = new Document("collMod", collection)
                .append("validator", validator)
                .append("validationLevel", "strict")
                .append("validationAction", "error");
        mongoTemplate.getDb().runCommand(command);
    }
}
