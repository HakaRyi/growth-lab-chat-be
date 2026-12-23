package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Updates {@code $jsonSchema} validation on {@code chat_channel_posts} to allow optional
 * sanitized {@code contentHtml} for Rich Text blog posts ({@code US-CHAT-V2-13}).
 */
@Change(id = "chat-014-add-rich-text-html-to-channel-posts", author = "gia", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0014__AddRichTextHtmlToChannelPostsChange {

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
    }
}
