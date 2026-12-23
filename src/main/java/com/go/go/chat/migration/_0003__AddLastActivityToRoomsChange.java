package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Updates the existing {@code chat_rooms} collection {@code $jsonSchema} validator via {@code collMod}
 * to document the optional {@code lastActivity} snapshot for unified room lists.
 */
@Change(id = "chat-003-add-last-activity-to-rooms", author = "gia", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0003__AddLastActivityToRoomsChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        if (!mongoTemplate.collectionExists(ChatMongoSchemaDefinitions.COLLECTION_ROOMS)) {
            return;
        }
        Document command = new Document("collMod", ChatMongoSchemaDefinitions.COLLECTION_ROOMS)
                .append("validator", ChatMongoSchemaDefinitions.roomsValidator())
                .append("validationLevel", "strict")
                .append("validationAction", "error");
        mongoTemplate.getDb().runCommand(command);
    }
}
