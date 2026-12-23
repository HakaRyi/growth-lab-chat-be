package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;

/**
 * Updates {@code $jsonSchema} validators on {@code chat_room_members}, {@code chat_messages}, and
 * {@code chat_channel_posts} for Phase 2 fields ({@code muted}, {@code attachmentIds},
 * {@code mentionedAccountIds}, {@code mentionAll}, {@code pinnedAt}, {@code pinnedBy}) and creates
 * partial {@code pinnedAt} indexes.
 */
@Change(id = "chat-007-add-phase2-fields", author = "gia", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0007__AddPhase2FieldsChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        updateValidator(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOM_MEMBERS,
                ChatMongoSchemaDefinitions.roomMembersValidator());
        updateValidator(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_MESSAGES,
                ChatMongoSchemaDefinitions.messagesValidator());
        updateValidator(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS,
                ChatMongoSchemaDefinitions.channelPostsValidator());

        if (mongoTemplate.collectionExists(ChatMongoSchemaDefinitions.COLLECTION_MESSAGES)) {
            mongoTemplate
                    .indexOps(ChatMongoSchemaDefinitions.COLLECTION_MESSAGES)
                    .createIndex(new Index()
                            .named(ChatMongoSchemaDefinitions.IDX_MESSAGES_ROOM_PINNED_DESC)
                            .on("roomId", Direction.ASC)
                            .on("pinnedAt", Direction.DESC)
                            .partial(PartialIndexFilter.of(ChatMongoSchemaDefinitions.pinnedPartialFilter())));
        }

        if (mongoTemplate.collectionExists(ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS)) {
            mongoTemplate
                    .indexOps(ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS)
                    .createIndex(new Index()
                            .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POSTS_PINNED_DESC)
                            .on("channelId", Direction.ASC)
                            .on("pinnedAt", Direction.DESC)
                            .partial(PartialIndexFilter.of(ChatMongoSchemaDefinitions.pinnedPartialFilter())));
        }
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
