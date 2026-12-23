package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Updates the existing {@code chat_messages} collection {@code $jsonSchema} validator via {@code collMod}
 * to allow the optional {@code hiddenByAccountIds} array for per-user "Delete for me" message hiding.
 */
@Change(id = "chat-005-add-hidden-by-account-ids-to-messages", author = "khang", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0005__AddHiddenByAccountIdsToMessagesChange {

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
