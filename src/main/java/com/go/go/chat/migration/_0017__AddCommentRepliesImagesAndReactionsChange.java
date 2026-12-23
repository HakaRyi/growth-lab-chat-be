package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;

/**
 * Updates {@code $jsonSchema} validation on {@code chat_channel_post_comments} and {@code chat_attachments}
 * for 2-level comment replies, single-image comment attachments, and per-account comment reactions,
 * and creates the parent comment index.
 */
@Change(id = "chat-017-add-comment-replies-images-reactions", author = "gia", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0017__AddCommentRepliesImagesAndReactionsChange {

    @Apply
    public void apply(MongoTemplate mongoTemplate) {
        String commentsCollection = ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POST_COMMENTS;
        if (mongoTemplate.collectionExists(commentsCollection)) {
            Document collModComments = new Document("collMod", commentsCollection)
                    .append("validator", ChatMongoSchemaDefinitions.channelPostCommentsValidator())
                    .append("validationLevel", "strict")
                    .append("validationAction", "error");
            mongoTemplate.getDb().runCommand(collModComments);

            mongoTemplate.indexOps(commentsCollection).createIndex(new Index()
                    .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POST_COMMENTS_PARENT_CREATED)
                    .on("postId", Direction.ASC)
                    .on("parentCommentId", Direction.ASC)
                    .on("createdAt", Direction.ASC));
        }

        String attachmentsCollection = ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS;
        if (mongoTemplate.collectionExists(attachmentsCollection)) {
            Document collModAttachments = new Document("collMod", attachmentsCollection)
                    .append("validator", ChatMongoSchemaDefinitions.attachmentsValidator())
                    .append("validationLevel", "strict")
                    .append("validationAction", "error");
            mongoTemplate.getDb().runCommand(collModAttachments);
        }
    }
}
