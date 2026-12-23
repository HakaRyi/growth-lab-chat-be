package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Relaxes {@code reactionType} on {@code chat_message_reactions} from the 6 legacy enum names
 * to any validated emoji string (1..32 chars) while application validation enforces the allowed catalog.
 */
@Change(id = "chat-015-expand-message-reaction-emoji-schema", author = "khang", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0015__ExpandMessageReactionEmojiSchemaChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        String collectionName = ChatMongoSchemaDefinitions.COLLECTION_MESSAGE_REACTIONS;
        if (!mongoTemplate.collectionExists(collectionName)) {
            return;
        }
        Document command = new Document("collMod", collectionName)
                .append("validator", ChatMongoSchemaDefinitions.messageReactionsValidator())
                .append("validationLevel", "strict")
                .append("validationAction", "error");
        mongoTemplate.getDb().runCommand(command);
    }
}
