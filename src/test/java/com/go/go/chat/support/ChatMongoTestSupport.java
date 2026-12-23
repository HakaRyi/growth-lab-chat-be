package com.go.go.chat.support;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

/**
 * Test helper that clears documents across all 6 Chat MongoDB collections without dropping
 * collections, preserving {@code $jsonSchema} validators and the 14 custom mandatory indexes.
 */
public final class ChatMongoTestSupport {

    private ChatMongoTestSupport() {
    }

    public static void clearChatCollections(MongoTemplate mongoTemplate) {
        mongoTemplate.remove(new Query(), ChatMongoSchemaDefinitions.COLLECTION_OUTBOX_EVENTS);
        mongoTemplate.remove(new Query(), ChatMongoSchemaDefinitions.COLLECTION_GROUP_INVITE_LINKS);
        mongoTemplate.remove(new Query(), ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS);
        mongoTemplate.remove(new Query(), ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POST_REACTIONS);
        mongoTemplate.remove(new Query(), ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS);
        mongoTemplate.remove(new Query(), ChatMongoSchemaDefinitions.COLLECTION_MESSAGES);
        mongoTemplate.remove(new Query(), ChatMongoSchemaDefinitions.COLLECTION_ROOM_MEMBERS);
        mongoTemplate.remove(new Query(), ChatMongoSchemaDefinitions.COLLECTION_ROOM_COUNTERS);
        mongoTemplate.remove(new Query(), ChatMongoSchemaDefinitions.COLLECTION_ROOMS);
    }
}
