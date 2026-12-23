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
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

/**
 * Updates {@code chat_channel_posts} schema validation and indexes for drafts and scheduled posts
 * ({@code US-CHAT-V2-19}), and backfills {@code publicationStatus = "PUBLISHED"} on legacy posts.
 */
@Change(id = "chat-015-add-channel-post-draft-and-schedule", author = "gia", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0015__AddChannelPostDraftAndScheduleChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        String collection = ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS;
        if (!mongoTemplate.collectionExists(collection)) {
            return;
        }

        Document command = new Document("collMod", collection)
                .append("validator", ChatMongoSchemaDefinitions.channelPostsValidator())
                .append("validationLevel", "strict")
                .append("validationAction", "error");
        mongoTemplate.getDb().runCommand(command);

        Query legacyQuery = new Query(new Criteria().orOperator(
                Criteria.where("publicationStatus").exists(false),
                Criteria.where("publicationStatus").is(null)));
        mongoTemplate.updateMulti(legacyQuery, new Update().set("publicationStatus", "PUBLISHED"), collection);

        mongoTemplate.indexOps(collection).createIndex(new Index()
                .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POSTS_AUTHOR_STATUS)
                .on("channelId", Direction.ASC)
                .on("authorAccountId", Direction.ASC)
                .on("publicationStatus", Direction.ASC)
                .on("createdAt", Direction.DESC));

        mongoTemplate.indexOps(collection).createIndex(new Index()
                .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POSTS_SCHEDULED_DUE)
                .on("publicationStatus", Direction.ASC)
                .on("nextPublishAttemptAt", Direction.ASC)
                .on("scheduledAt", Direction.ASC)
                .partial(PartialIndexFilter.of(ChatMongoSchemaDefinitions.scheduledPostsPartialFilter())));
    }
}
