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
 * Creates {@code chat_group_invite_links} with strict {@code $jsonSchema} validation and
 * required tokenHash unique + room lifecycle indexes ({@code GOP-50 / US-CHAT-V2-12}).
 */
@Change(id = "chat-012-create-chat-group-invite-links", author = "luanlnd", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0012__CreateChatGroupInviteLinksChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        String collection = ChatMongoSchemaDefinitions.COLLECTION_GROUP_INVITE_LINKS;
        if (!mongoTemplate.collectionExists(collection)) {
            CollectionOptions options = CollectionOptions.empty()
                    .validator(Validator.document(ChatMongoSchemaDefinitions.groupInviteLinksValidator()))
                    .strictValidation()
                    .failOnValidationError();
            mongoTemplate.createCollection(collection, options);
        } else {
            Document command = new Document("collMod", collection)
                    .append("validator", ChatMongoSchemaDefinitions.groupInviteLinksValidator())
                    .append("validationLevel", "strict")
                    .append("validationAction", "error");
            mongoTemplate.getDb().runCommand(command);
        }

        mongoTemplate.indexOps(collection).createIndex(new Index()
                .named(ChatMongoSchemaDefinitions.IDX_GROUP_INVITE_LINKS_TOKEN_HASH)
                .on("tokenHash", Direction.ASC)
                .unique());

        mongoTemplate.indexOps(collection).createIndex(new Index()
                .named(ChatMongoSchemaDefinitions.IDX_GROUP_INVITE_LINKS_ROOM_STATUS_CREATED)
                .on("roomId", Direction.ASC)
                .on("status", Direction.ASC)
                .on("createdAt", Direction.DESC));
    }
}
