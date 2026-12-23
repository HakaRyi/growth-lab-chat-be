package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Updates {@code $jsonSchema} validators on {@code chat_rooms}, {@code chat_attachments}, and
 * {@code chat_messages} to support shared room appearance, {@code ROOM_WALLPAPER} attachments, and
 * appearance system events.
 */
@Change(id = "chat-018-add-room-appearance-support", author = "luanlnd", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0018__AddRoomAppearanceSupportChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        updateValidator(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOMS,
                ChatMongoSchemaDefinitions.roomsValidator());
        updateValidator(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS,
                ChatMongoSchemaDefinitions.attachmentsValidator());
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
