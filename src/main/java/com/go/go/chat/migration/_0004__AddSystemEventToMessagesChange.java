package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Updates the existing {@code chat_messages} collection {@code $jsonSchema} validator via {@code collMod}
 * to allow optional {@code systemEventType} and {@code systemTargetAccountId} fields for Group Chat system messages.
 */
@Change(id = "chat-004-add-system-event-to-messages", author = "luan", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0004__AddSystemEventToMessagesChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        if (!mongoTemplate.collectionExists(ChatMongoSchemaDefinitions.COLLECTION_MESSAGES)) {
            return;
        }
        Document command = new Document("collMod", ChatMongoSchemaDefinitions.COLLECTION_MESSAGES)
                .append("validator", ChatMongoSchemaDefinitions.messagesValidator())
                .append("validationLevel", "strict")
                .append("validationAction", "error");
        mongoTemplate.getDb().runCommand(command);
    }
}
