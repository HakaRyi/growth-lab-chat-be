package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.mongodb.core.CollectionOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.validation.Validator;

/**
 * Creates the {@code chat_account_presence} collection with strict {@code $jsonSchema} validation
 * to persist account Last Seen timestamps and Presence privacy settings (US-CHAT-V2-08).
 */
@Change(id = "chat-010-create-account-presence", author = "khang", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0010__CreateAccountPresenceCollectionChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        String collection = ChatMongoSchemaDefinitions.COLLECTION_ACCOUNT_PRESENCE;
        if (!mongoTemplate.collectionExists(collection)) {
            CollectionOptions options = CollectionOptions.empty()
                    .validator(Validator.document(ChatMongoSchemaDefinitions.accountPresenceValidator()))
                    .strictValidation()
                    .failOnValidationError();
            mongoTemplate.createCollection(collection, options);
        } else {
            Document command = new Document("collMod", collection)
                    .append("validator", ChatMongoSchemaDefinitions.accountPresenceValidator())
                    .append("validationLevel", "strict")
                    .append("validationAction", "error");
            mongoTemplate.getDb().runCommand(command);
        }
    }
}
