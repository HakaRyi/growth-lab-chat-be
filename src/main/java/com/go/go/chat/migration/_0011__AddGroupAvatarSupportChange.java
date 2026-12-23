package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Updates {@code $jsonSchema} validators on {@code chat_rooms} and {@code chat_attachments}
 * to allow Group Chat {@code avatarAttachmentId}/{@code avatarUrl} and {@code GROUP_AVATAR} attachment targets.
 */
@Change(id = "chat-011-add-group-avatar-support", author = "luanlnd", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0011__AddGroupAvatarSupportChange {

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
