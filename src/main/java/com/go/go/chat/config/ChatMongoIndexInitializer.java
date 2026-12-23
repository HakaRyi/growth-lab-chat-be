package com.go.go.chat.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.mongodb.autoconfigure.MongoConnectionDetails;
import org.springframework.boot.mongodb.autoconfigure.PropertiesMongoConnectionDetails;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.CollectionOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;
import org.springframework.data.mongodb.core.validation.Validator;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Ensures the 6 Chat collections (with strict {@code $jsonSchema} validators when newly
 * created) and all 15 custom mandatory indexes exist idempotently at startup, matching
 * {@code docs/chat/scripts/init-chat-mongodb.mongosh.js}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatMongoIndexInitializer implements SmartInitializingSingleton {

    private final ObjectProvider<MongoTemplate> mongoTemplateProvider;
    private final ObjectProvider<MongoConnectionDetails> connectionDetailsProvider;
    private final Environment environment;

    @Override
    public void afterSingletonsInstantiated() {
        if (!shouldInitialize()) {
            log.info(
                    "Skipping Chat MongoDB index initialization in test profile without explicit MongoDB URI/host or @ServiceConnection");
            return;
        }
        MongoTemplate mongoTemplate = mongoTemplateProvider.getIfAvailable();
        if (mongoTemplate == null) {
            return;
        }
        ensureCollection(
                mongoTemplate, ChatMongoSchemaDefinitions.COLLECTION_ROOMS, ChatMongoSchemaDefinitions.roomsValidator());
        ensureCollection(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOM_MEMBERS,
                ChatMongoSchemaDefinitions.roomMembersValidator());
        ensureCollection(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_MESSAGES,
                ChatMongoSchemaDefinitions.messagesValidator());
        ensureCollection(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOM_COUNTERS,
                ChatMongoSchemaDefinitions.countersValidator());
        ensureCollection(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS,
                ChatMongoSchemaDefinitions.channelPostsValidator());
        ensureCollection(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POST_REACTIONS,
                ChatMongoSchemaDefinitions.channelPostReactionsValidator());
        ensureCollection(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POST_COMMENTS,
                ChatMongoSchemaDefinitions.channelPostCommentsValidator());
        ensureCollection(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS,
                ChatMongoSchemaDefinitions.attachmentsValidator());
        ensureCollection(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_OUTBOX_EVENTS,
                ChatMongoSchemaDefinitions.outboxEventsValidator());
        ensureCollection(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_PROCESSED_EVENTS,
                ChatMongoSchemaDefinitions.processedEventsValidator());
        ensureCollection(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_GROUP_INVITE_LINKS,
                ChatMongoSchemaDefinitions.groupInviteLinksValidator());

        ensureRoomIndexes(mongoTemplate);
        ensureMemberIndexes(mongoTemplate);
        ensureMessageIndexes(mongoTemplate);
        ensureChannelPostIndexes(mongoTemplate);
        ensureChannelPostReactionIndexes(mongoTemplate);
        ensureChannelPostCommentIndexes(mongoTemplate);
        ensureAttachmentIndexes(mongoTemplate);
        ensureOutboxEventIndexes(mongoTemplate);
        ensureProcessedEventIndexes(mongoTemplate);
        ensureGroupInviteLinkIndexes(mongoTemplate);
    }

    /** Returns whether eager schema/index initialization should execute in the active environment. */
    public boolean shouldInitialize() {
        if (!environment.acceptsProfiles(Profiles.of("test"))) {
            return true;
        }
        if (StringUtils.hasText(environment.getProperty("spring.mongodb.uri"))
                || StringUtils.hasText(environment.getProperty("spring.mongodb.host"))) {
            return true;
        }
        MongoConnectionDetails details = connectionDetailsProvider.getIfAvailable();
        return details != null && !(details instanceof PropertiesMongoConnectionDetails);
    }

    private void ensureCollection(MongoTemplate mongoTemplate, String collectionName, Document validatorDocument) {
        if (!mongoTemplate.collectionExists(collectionName)) {
            CollectionOptions options = CollectionOptions.empty()
                    .validator(Validator.document(validatorDocument))
                    .strictValidation()
                    .failOnValidationError();
            mongoTemplate.createCollection(collectionName, options);
        }
    }

    private void ensureRoomIndexes(MongoTemplate mongoTemplate) {
        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOMS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_ROOMS_DM_DIRECT_KEY)
                        .on("directKey", Direction.ASC)
                        .unique()
                        .partial(PartialIndexFilter.of(ChatMongoSchemaDefinitions.dmDirectKeyPartialFilter())));

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOMS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_ROOMS_CHANNEL_NAME)
                        .on("projectId", Direction.ASC)
                        .on("nameKey", Direction.ASC)
                        .unique()
                        .partial(PartialIndexFilter.of(ChatMongoSchemaDefinitions.channelNamePartialFilter())));

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOMS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_ROOMS_PROJECT_DEFAULT)
                        .on("projectId", Direction.ASC)
                        .on("roomType", Direction.ASC)
                        .unique()
                        .partial(PartialIndexFilter.of(ChatMongoSchemaDefinitions.projectDefaultChannelPartialFilter())));

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOMS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_ROOMS_IDEMPOTENCY)
                        .on("createdBy", Direction.ASC)
                        .on("idempotencyKey", Direction.ASC)
                        .unique()
                        .partial(PartialIndexFilter.of(ChatMongoSchemaDefinitions.roomIdempotencyPartialFilter())));

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOMS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_ROOMS_PROJECT_TYPE_ARCHIVED)
                        .on("projectId", Direction.ASC)
                        .on("roomType", Direction.ASC)
                        .on("archivedAt", Direction.ASC)
                        .on("updatedAt", Direction.DESC));
    }

    private void ensureMemberIndexes(MongoTemplate mongoTemplate) {
        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOM_MEMBERS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_MEMBERS_ROOM_ACCOUNT)
                        .on("roomId", Direction.ASC)
                        .on("accountId", Direction.ASC)
                        .unique());

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOM_MEMBERS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_MEMBERS_ACCOUNT_STATUS)
                        .on("accountId", Direction.ASC)
                        .on("status", Direction.ASC)
                        .on("projectId", Direction.ASC));

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ROOM_MEMBERS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_MEMBERS_ROOM_STATUS)
                        .on("roomId", Direction.ASC)
                        .on("status", Direction.ASC));
    }

    private void ensureMessageIndexes(MongoTemplate mongoTemplate) {
        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_MESSAGES,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_MESSAGES_ROOM_SEQ)
                        .on("roomId", Direction.ASC)
                        .on("seq", Direction.ASC)
                        .unique());

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_MESSAGES,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_MESSAGES_ROOM_CLIENT_MSG)
                        .on("roomId", Direction.ASC)
                        .on("clientMessageId", Direction.ASC)
                        .unique());

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_MESSAGES,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_MESSAGES_ROOM_SEQ_DESC)
                        .on("roomId", Direction.ASC)
                        .on("seq", Direction.DESC));

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_MESSAGES,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_MESSAGES_ROOM_PINNED_DESC)
                        .on("roomId", Direction.ASC)
                        .on("pinnedAt", Direction.DESC)
                        .partial(PartialIndexFilter.of(ChatMongoSchemaDefinitions.pinnedPartialFilter())));
    }

    private void ensureChannelPostIndexes(MongoTemplate mongoTemplate) {
        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POSTS_CLIENT_POST)
                        .on("channelId", Direction.ASC)
                        .on("clientPostId", Direction.ASC)
                        .unique());

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POSTS_CHANNEL_CREATED_DESC)
                        .on("channelId", Direction.ASC)
                        .on("createdAt", Direction.DESC)
                        .on("_id", Direction.DESC));

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POSTS_PINNED_DESC)
                        .on("channelId", Direction.ASC)
                        .on("pinnedAt", Direction.DESC)
                        .partial(PartialIndexFilter.of(ChatMongoSchemaDefinitions.pinnedPartialFilter())));

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POSTS_AUTHOR_STATUS)
                        .on("channelId", Direction.ASC)
                        .on("authorAccountId", Direction.ASC)
                        .on("publicationStatus", Direction.ASC)
                        .on("createdAt", Direction.DESC));

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POSTS_SCHEDULED_DUE)
                        .on("publicationStatus", Direction.ASC)
                        .on("nextPublishAttemptAt", Direction.ASC)
                        .on("scheduledAt", Direction.ASC)
                        .partial(PartialIndexFilter.of(ChatMongoSchemaDefinitions.scheduledPostsPartialFilter())));
    }

    private void ensureChannelPostReactionIndexes(MongoTemplate mongoTemplate) {
        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POST_REACTIONS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POST_REACTIONS_POST_ACCOUNT)
                        .on("postId", Direction.ASC)
                        .on("accountId", Direction.ASC)
                        .unique());

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POST_REACTIONS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POST_REACTIONS_POST_TYPE)
                        .on("postId", Direction.ASC)
                        .on("reactionType", Direction.ASC));
    }

    private void ensureChannelPostCommentIndexes(MongoTemplate mongoTemplate) {
        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POST_COMMENTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POST_COMMENTS_CLIENT_COMMENT)
                        .on("postId", Direction.ASC)
                        .on("clientCommentId", Direction.ASC)
                        .unique());

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POST_COMMENTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POST_COMMENTS_POST_CREATED_ASC)
                        .on("postId", Direction.ASC)
                        .on("createdAt", Direction.ASC)
                        .on("_id", Direction.ASC));

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POST_COMMENTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_CHANNEL_POST_COMMENTS_PARENT_CREATED)
                        .on("postId", Direction.ASC)
                        .on("parentCommentId", Direction.ASC)
                        .on("createdAt", Direction.ASC));
    }

    private void ensureAttachmentIndexes(MongoTemplate mongoTemplate) {
        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_ATTACHMENTS_STORAGE_KEY)
                        .on("storageKey", Direction.ASC)
                        .unique());

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_ATTACHMENTS_PENDING_CREATED_AT)
                        .on("createdAt", Direction.ASC)
                        .partial(PartialIndexFilter.of(ChatMongoSchemaDefinitions.attachmentsPendingPartialFilter())));

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_ATTACHMENTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_ATTACHMENTS_TARGET)
                        .on("targetType", Direction.ASC)
                        .on("targetId", Direction.ASC));
    }

    private void ensureOutboxEventIndexes(MongoTemplate mongoTemplate) {
        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_OUTBOX_EVENTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_OUTBOX_EVENTS_EVENT_ID)
                        .on("eventId", Direction.ASC)
                        .unique());

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_OUTBOX_EVENTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_OUTBOX_EVENTS_PENDING_NEXT)
                        .on("status", Direction.ASC)
                        .on("nextAttemptAt", Direction.ASC)
                        .partial(PartialIndexFilter.of(
                                ChatMongoSchemaDefinitions.outboxEventsPendingPartialFilter())));
    }

    private void ensureGroupInviteLinkIndexes(MongoTemplate mongoTemplate) {
        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_GROUP_INVITE_LINKS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_GROUP_INVITE_LINKS_TOKEN_HASH)
                        .on("tokenHash", Direction.ASC)
                        .unique());

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_GROUP_INVITE_LINKS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_GROUP_INVITE_LINKS_ROOM_STATUS_CREATED)
                        .on("roomId", Direction.ASC)
                        .on("status", Direction.ASC)
                        .on("createdAt", Direction.DESC));
    }

    private void ensureProcessedEventIndexes(MongoTemplate mongoTemplate) {
        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_PROCESSED_EVENTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_PROCESSED_EVENT_ID_CONSUMER)
                        .on("eventId", Direction.ASC)
                        .on("consumerGroup", Direction.ASC)
                        .unique());

        ensureIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_PROCESSED_EVENTS,
                new Index()
                        .named(ChatMongoSchemaDefinitions.IDX_PROCESSED_EXPIRES_AT)
                        .on("expiresAt", Direction.ASC)
                        .expire(0));
    }

    private void ensureIndex(MongoTemplate mongoTemplate, String collectionName, Index index) {
        mongoTemplate.indexOps(collectionName).createIndex(index);
    }
}
