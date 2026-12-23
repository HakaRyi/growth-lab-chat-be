package com.go.go.chat.config;

import java.util.Arrays;
import java.util.List;
import org.bson.Document;

/**
 * Single source of truth for Chat MongoDB collection names, index names, partial
 * filters, and BSON {@code $jsonSchema} validation definitions.
 */
public final class ChatMongoSchemaDefinitions {

    public static final String COLLECTION_ROOMS = "chat_rooms";
    public static final String COLLECTION_ROOM_MEMBERS = "chat_room_members";
    public static final String COLLECTION_MESSAGES = "chat_messages";
    public static final String COLLECTION_ROOM_COUNTERS = "chat_room_counters";
    public static final String COLLECTION_CHANNEL_POSTS = "chat_channel_posts";
    public static final String COLLECTION_CHANNEL_POST_REACTIONS = "chat_channel_post_reactions";
    public static final String COLLECTION_CHANNEL_POST_COMMENTS = "chat_channel_post_comments";
    public static final String COLLECTION_MESSAGE_REACTIONS = "chat_message_reactions";
    public static final String COLLECTION_ATTACHMENTS = "chat_attachments";
    public static final String COLLECTION_ACCOUNT_PRESENCE = "chat_account_presence";
    public static final String COLLECTION_OUTBOX_EVENTS = "outbox_events";
    public static final String COLLECTION_PROCESSED_EVENTS = "processed_events";
    public static final String COLLECTION_GROUP_INVITE_LINKS = "chat_group_invite_links";

    public static final String IDX_ROOMS_DM_DIRECT_KEY = "uq_chat_rooms_dm_direct_key";
    public static final String IDX_ROOMS_CHANNEL_NAME = "uq_chat_rooms_channel_name";
    public static final String IDX_ROOMS_PROJECT_DEFAULT = "uq_chat_rooms_project_default";
    public static final String IDX_ROOMS_IDEMPOTENCY = "uq_chat_rooms_idempotency";
    public static final String IDX_ROOMS_PROJECT_TYPE_ARCHIVED = "ix_chat_rooms_project_type_archived";

    public static final String IDX_MEMBERS_ROOM_ACCOUNT = "uq_chat_room_members_room_account";
    public static final String IDX_MEMBERS_ACCOUNT_STATUS = "ix_chat_room_members_account_status";
    public static final String IDX_MEMBERS_ROOM_STATUS = "ix_chat_room_members_room_status";

    public static final String IDX_MESSAGES_ROOM_SEQ = "uq_chat_messages_room_seq";
    public static final String IDX_MESSAGES_ROOM_CLIENT_MSG = "uq_chat_messages_room_client_msg";
    public static final String IDX_MESSAGES_ROOM_SEQ_DESC = "ix_chat_messages_room_seq_desc";
    public static final String IDX_MESSAGES_ROOM_PINNED_DESC = "ix_chat_messages_room_pinned_desc";

    public static final String IDX_CHANNEL_POSTS_CLIENT_POST = "uq_chat_channel_posts_client_post";
    public static final String IDX_CHANNEL_POSTS_CHANNEL_CREATED_DESC = "ix_chat_channel_posts_channel_created_desc";
    public static final String IDX_CHANNEL_POSTS_PINNED_DESC = "ix_chat_channel_posts_pinned_desc";
    public static final String IDX_CHANNEL_POSTS_AUTHOR_STATUS = "ix_chat_channel_posts_author_status";
    public static final String IDX_CHANNEL_POSTS_SCHEDULED_DUE = "ix_chat_channel_posts_scheduled_due";

    public static final String IDX_CHANNEL_POST_REACTIONS_POST_ACCOUNT = "uq_chat_channel_post_reactions_post_account";
    public static final String IDX_CHANNEL_POST_REACTIONS_POST_TYPE = "ix_chat_channel_post_reactions_post_type";

    public static final String IDX_CHANNEL_POST_COMMENTS_CLIENT_COMMENT = "uq_chat_channel_post_comments_client_comment";
    public static final String IDX_CHANNEL_POST_COMMENTS_POST_CREATED_ASC = "ix_chat_channel_post_comments_post_created_asc";
    public static final String IDX_CHANNEL_POST_COMMENTS_PARENT_CREATED =
            "ix_chat_channel_post_comments_parent_created";

    public static final String IDX_MESSAGE_REACTIONS_MSG_ACCOUNT = "uq_chat_message_reactions_msg_account";
    public static final String IDX_MESSAGE_REACTIONS_ROOM_MSG = "ix_chat_message_reactions_room_msg";

    public static final String IDX_ATTACHMENTS_STORAGE_KEY = "uq_chat_attachments_storage_key";
    public static final String IDX_ATTACHMENTS_PENDING_CREATED_AT = "ix_chat_attachments_pending_created_at";
    public static final String IDX_ATTACHMENTS_TARGET = "ix_chat_attachments_target";

    public static final String IDX_OUTBOX_EVENTS_EVENT_ID = "uq_outbox_events_event_id";
    public static final String IDX_OUTBOX_EVENTS_PENDING_NEXT = "ix_outbox_events_pending_next";
    public static final String IDX_PROCESSED_EVENT_ID_CONSUMER = "uq_processed_events_event_consumer";
    public static final String IDX_PROCESSED_EXPIRES_AT = "ix_processed_events_expires_at_ttl";
    public static final String IDX_GROUP_INVITE_LINKS_TOKEN_HASH = "uq_chat_group_invite_links_token_hash";
    public static final String IDX_GROUP_INVITE_LINKS_ROOM_STATUS_CREATED =
            "ix_chat_group_invite_links_room_status_created";

    private static final String BSON_TYPE = "bsonType";
    private static final String PROPERTIES = "properties";

    private ChatMongoSchemaDefinitions() {
    }

    public static Document dmDirectKeyPartialFilter() {
        return new Document("roomType", "DM");
    }

    public static Document channelNamePartialFilter() {
        return new Document("roomType", "CHANNEL")
                .append("projectId", new Document("$type", "binData"))
                .append("nameKey", new Document("$type", "string"));
    }

    public static Document projectDefaultChannelPartialFilter() {
        return new Document("isDefault", true)
                .append("projectId", new Document("$type", "binData"));
    }

    public static Document roomIdempotencyPartialFilter() {
        return new Document("idempotencyKey", new Document("$type", "string"));
    }

    public static Document attachmentsPendingPartialFilter() {
        return new Document("status", "PENDING");
    }

    public static Document outboxEventsPendingPartialFilter() {
        return new Document("status", new Document("$in", List.of("PENDING", "PROCESSING")));
    }

    public static Document pinnedPartialFilter() {
        return new Document("pinnedAt", new Document("$type", "date"));
    }

    public static Document scheduledPostsPartialFilter() {
        return new Document("publicationStatus", new Document("$in", List.of("SCHEDULED", "PUBLISHING")));
    }

    public static Document roomsValidator() {
        return new Document("$jsonSchema", roomsJsonSchema());
    }

    public static Document roomsJsonSchema() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("roomType", new Document(BSON_TYPE, "string").append("enum", List.of("DM", "GROUP", "CHANNEL")))
                .append("projectId", nullable("binData"))
                .append("isDefault", bsonType("bool"))
                .append(
                        "status",
                        new Document(BSON_TYPE, List.of("string", "null"))
                                .append(
                                        "enum",
                                        Arrays.asList(
                                                "ACTIVE",
                                                "PENDING_ACTIVATION",
                                                "SUSPENDED_MIN_MEMBERS",
                                                "ARCHIVED",
                                                null)))
                .append("name", new Document(BSON_TYPE, List.of("string", "null")).append("maxLength", 120))
                .append("nameKey", new Document(BSON_TYPE, List.of("string", "null")).append("maxLength", 120))
                .append("description", new Document(BSON_TYPE, List.of("string", "null")).append("maxLength", 500))
                .append("avatarAttachmentId", nullable("binData"))
                .append("avatarUrl", new Document(BSON_TYPE, List.of("string", "null")).append("maxLength", 1024))
                .append("directKey", nullable("string"))
                .append("requireApproval", bsonType("bool"))
                .append("lastSeq", nonNegativeNumber())
                .append("idempotencyKey", nullable("string"))
                .append("createdBy", bsonType("binData"))
                .append("archivedAt", nullable("date"))
                .append("archivedBy", nullable("binData"))
                .append("createdAt", bsonType("date"))
                .append("updatedAt", bsonType("date"))
                .append("lastActivity", roomLastActivitySchema())
                .append("appearance", roomAppearanceSchema());

        return objectSchema(
                List.of("_id", "roomType", "isDefault", "requireApproval", "lastSeq", "createdBy", "createdAt", "updatedAt"),
                props);
    }

    public static Document roomMembersValidator() {
        return new Document("$jsonSchema", roomMembersJsonSchema());
    }

    public static Document roomMembersJsonSchema() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("roomId", bsonType("binData"))
                .append("projectId", nullable("binData"))
                .append("accountId", bsonType("binData"))
                .append("roomRole", new Document(BSON_TYPE, "string").append("enum", List.of("ADMIN", "MEMBER")))
                .append(
                        "status",
                        new Document(BSON_TYPE, "string").append("enum", List.of("ACTIVE", "PENDING_APPROVAL", "REMOVED")))
                .append("addedBy", bsonType("binData"))
                .append("approvedBy", nullable("binData"))
                .append("lastReadSeq", nonNegativeNumber())
                .append("visibleFromSeq", new Document(BSON_TYPE, List.of("number", "null")).append("minimum", 0))
                .append("muted", nullable("bool"))
                .append("joinedAt", nullable("date"))
                .append("removedAt", nullable("date"))
                .append("removedBy", nullable("binData"));

        return objectSchema(
                List.of("_id", "roomId", "accountId", "roomRole", "status", "addedBy", "lastReadSeq"),
                props);
    }

    public static Document messagesValidator() {
        return new Document("$jsonSchema", messagesJsonSchema());
    }

    public static Document messagesJsonSchema() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("roomId", bsonType("binData"))
                .append("projectId", nullable("binData"))
                .append("senderAccountId", bsonType("binData"))
                .append("seq", new Document(BSON_TYPE, "number").append("minimum", 1))
                .append("clientMessageId", bsonType("binData"))
                .append("content", nullable("string"))
                .append("sharedPostId", nullable("binData"))
                .append("replyToMessageId", nullable("binData"))
                .append("attachmentIds", nullableBinDataArray())
                .append("mentionedAccountIds", nullableBinDataArray())
                .append("mentionAll", nullable("bool"))
                .append("pinnedAt", nullable("date"))
                .append("pinnedBy", nullable("binData"))
                .append("editedAt", nullable("date"))
                .append("revokedAt", nullable("date"))
                .append("revokedBy", nullable("binData"))
                .append(
                        "systemEventType",
                        new Document(BSON_TYPE, List.of("string", "null"))
                                .append(
                                        "enum",
                                        Arrays.asList(
                                                "MEMBER_ADDED",
                                                "MEMBER_JOINED_BY_LINK",
                                                "MEMBER_APPROVED",
                                                "MEMBER_LEFT",
                                                "MEMBER_REMOVED",
                                                "ADMIN_TRANSFERRED",
                                                "GROUP_ARCHIVED",
                                                "ROOM_APPEARANCE_UPDATED",
                                                "ROOM_APPEARANCE_RESET",
                                                null)))
                .append("systemTargetAccountId", nullable("binData"))
                .append("hiddenByAccountIds", nullableBinDataArray())
                .append("attachmentIds", nullableBinDataArray())
                .append("gif", messageGifSchema())
                .append("mentionedAccountIds", nullableBinDataArray())
                .append("mentionAll", nullable("bool"))
                .append("pinnedAt", nullable("date"))
                .append("pinnedBy", nullable("binData"))
                .append("createdAt", bsonType("date"));

        return objectSchema(
                        List.of("_id", "roomId", "senderAccountId", "seq", "clientMessageId", "createdAt"),
                        props)
                .append("anyOf", messageContentAnyOf());
    }

    public static Document countersValidator() {
        return new Document("$jsonSchema", countersJsonSchema());
    }

    public static Document countersJsonSchema() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("lastSeq", nonNegativeNumber());

        return objectSchema(List.of("_id", "lastSeq"), props);
    }

    public static Document channelPostsValidator() {
        return new Document("$jsonSchema", channelPostsJsonSchema());
    }

    public static Document channelPostsJsonSchema() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("channelId", bsonType("binData"))
                .append("projectId", nullable("binData"))
                .append("authorAccountId", bsonType("binData"))
                .append("clientPostId", bsonType("binData"))
                .append("title", new Document(BSON_TYPE, List.of("string", "null")).append("maxLength", 200))
                .append(
                        "postCategory",
                        new Document(BSON_TYPE, "string").append("enum", List.of("ANNOUNCEMENT", "GENERAL")))
                .append("content", nullable("string"))
                .append("contentHtml", nullable("string"))
                .append("sharedPostId", nullable("binData"))
                .append("replyToMessageId", nullable("binData"))
                .append("attachmentIds", nullableBinDataArray())
                .append("mentionedAccountIds", nullableBinDataArray())
                .append("mentionAll", nullable("bool"))
                .append("pinnedAt", nullable("date"))
                .append("pinnedBy", nullable("binData"))
                .append("editedAt", nullable("date"))
                .append("deletedAt", nullable("date"))
                .append("deletedBy", nullable("binData"))
                .append("createdAt", bsonType("date"))
                .append(
                        "publicationStatus",
                        new Document(BSON_TYPE, List.of("string", "null"))
                                .append(
                                        "enum",
                                        Arrays.asList(
                                                "PUBLISHED",
                                                "DRAFT",
                                                "SCHEDULED",
                                                "PUBLISHING",
                                                "ACTION_REQUIRED",
                                                "PUBLISH_FAILED",
                                                null)))
                .append("scheduledAt", nullable("date"))
                .append("scheduleTimezone", new Document(BSON_TYPE, List.of("string", "null")).append("maxLength", 64))
                .append("publishedAt", nullable("date"))
                .append("publishLeaseExpiresAt", nullable("date"))
                .append("nextPublishAttemptAt", nullable("date"))
                .append(
                        "publishRetryCount",
                        new Document(BSON_TYPE, List.of("number", "null")).append("minimum", 0))
                .append("publishFailureReason", new Document(BSON_TYPE, List.of("string", "null")).append("maxLength", 500));

        return objectSchema(
                        List.of("_id", "channelId", "authorAccountId", "clientPostId", "postCategory", "createdAt"),
                        props)
                .append("anyOf", contentOrSharedPostAnyOf());
    }

    public static Document channelPostReactionsValidator() {
        return new Document("$jsonSchema", channelPostReactionsJsonSchema());
    }

    public static Document channelPostReactionsJsonSchema() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("postId", bsonType("binData"))
                .append("channelId", bsonType("binData"))
                .append("projectId", nullable("binData"))
                .append("accountId", bsonType("binData"))
                .append(
                        "reactionType",
                        new Document(BSON_TYPE, "string")
                                .append("enum", List.of("LIKE", "HEART", "LAUGH", "WOW", "SAD", "ANGRY")))
                .append("createdAt", bsonType("date"))
                .append("updatedAt", bsonType("date"));

        return objectSchema(
                List.of("_id", "postId", "channelId", "accountId", "reactionType", "createdAt", "updatedAt"),
                props);
    }

    public static Document channelPostCommentsValidator() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("postId", bsonType("binData"))
                .append("channelId", bsonType("binData"))
                .append("projectId", nullable("binData"))
                .append("authorAccountId", bsonType("binData"))
                .append("clientCommentId", bsonType("binData"))
                .append("content", nullable("string"))
                .append("parentCommentId", nullable("binData"))
                .append("replyToCommentId", nullable("binData"))
                .append("replyToAccountId", nullable("binData"))
                .append("attachmentIds", nullableBinDataArray())
                .append("reactions", new Document(BSON_TYPE, List.of("object", "null")))
                .append("editedAt", nullable("date"))
                .append("deletedAt", nullable("date"))
                .append("deletedBy", nullable("binData"))
                .append("createdAt", bsonType("date"));

        return new Document(
                "$jsonSchema",
                objectSchema(
                                List.of("_id", "postId", "channelId", "authorAccountId", "clientCommentId", "createdAt"),
                                props)
                        .append("anyOf", commentContentOrAttachmentAnyOf()));
    }

    public static Document messageReactionsValidator() {
        return new Document("$jsonSchema", messageReactionsJsonSchema());
    }

    public static Document messageReactionsJsonSchema() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("roomId", bsonType("binData"))
                .append("messageId", bsonType("binData"))
                .append("accountId", bsonType("binData"))
                .append(
                        "reactionType",
                        new Document(BSON_TYPE, "string")
                                .append("minLength", 1)
                                .append("maxLength", 32))
                .append("createdAt", bsonType("date"))
                .append("updatedAt", bsonType("date"));

        return objectSchema(
                List.of("_id", "roomId", "messageId", "accountId", "reactionType", "createdAt", "updatedAt"),
                props);
    }

    public static Document attachmentsValidator() {
        return new Document("$jsonSchema", attachmentsJsonSchema());
    }

    public static Document attachmentsJsonSchema() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("roomId", bsonType("binData"))
                .append("projectId", nullable("binData"))
                .append("uploaderAccountId", bsonType("binData"))
                .append("storageKey", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append(
                        "originalFilename",
                        new Document(BSON_TYPE, "string").append("minLength", 1).append("maxLength", 255))
                .append("contentType", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("mediaKind", new Document(BSON_TYPE, "string").append("enum", List.of("IMAGE", "DOCUMENT")))
                .append("sizeBytes", new Document(BSON_TYPE, "number").append("minimum", 1))
                .append(
                        "status",
                        new Document(BSON_TYPE, "string").append("enum", List.of("PENDING", "ATTACHED", "DELETED")))
                .append(
                        "targetType",
                        new Document(BSON_TYPE, List.of("string", "null"))
                                .append(
                                        "enum",
                                        Arrays.asList(
                                                "MESSAGE",
                                                "CHANNEL_POST",
                                                "GROUP_AVATAR",
                                                "ROOM_WALLPAPER",
                                                "CHANNEL_POST_COMMENT",
                                                null)))
                .append("targetId", nullable("binData"))
                .append("createdAt", bsonType("date"))
                .append("attachedAt", nullable("date"))
                .append("deletedAt", nullable("date"));

        return objectSchema(
                List.of(
                        "_id",
                        "roomId",
                        "uploaderAccountId",
                        "storageKey",
                        "originalFilename",
                        "contentType",
                        "mediaKind",
                        "sizeBytes",
                        "status",
                        "createdAt"),
                props);
    }

    private static Document roomLastActivitySchema() {
        Document props = new Document()
                .append("sourceId", bsonType("binData"))
                .append(
                        "kind",
                        new Document(BSON_TYPE, "string")
                                .append("enum", List.of("MESSAGE", "POST", "SHARED_POST", "GIF", "REVOKED", "DELETED")))
                .append("senderAccountId", bsonType("binData"))
                .append("previewText", nullable("string"))
                .append("occurredAt", bsonType("date"));

        return new Document(BSON_TYPE, List.of("object", "null")).append(PROPERTIES, props);
    }

    private static Document roomAppearanceSchema() {
        Document props = new Document()
                .append(
                        "wallpaperType",
                        new Document(BSON_TYPE, "string").append("enum", List.of("NONE", "PRESET", "CUSTOM")))
                .append("wallpaperPresetId", new Document(BSON_TYPE, List.of("string", "null")).append("maxLength", 64))
                .append("wallpaperAttachmentId", nullable("binData"))
                .append(
                        "derivedAccentColor",
                        new Document(BSON_TYPE, List.of("string", "null")).append("maxLength", 16))
                .append("wallpaperIsDark", nullable("bool"))
                .append(
                        "wallpaperOverlayOpacity",
                        new Document(BSON_TYPE, "number").append("minimum", 0).append("maximum", 80))
                .append(
                        "wallpaperBlurPx",
                        new Document(BSON_TYPE, "number").append("minimum", 0).append("maximum", 20))
                .append(
                        "bubbleStyle",
                        new Document(BSON_TYPE, "string").append("enum", List.of("SOLID", "GLASS", "OUTLINE")))
                .append(
                        "bubbleMotion",
                        new Document(BSON_TYPE, "string").append("enum", List.of("NONE", "SLIDE", "BOUNCE", "FADE")))
                .append("updatedByAccountId", nullable("binData"))
                .append("updatedAt", nullable("date"));

        return new Document(BSON_TYPE, List.of("object", "null")).append(PROPERTIES, props);
    }

    private static Document messageGifSchema() {
        Document props = new Document()
                .append("provider", bsonType("string"))
                .append("gifId", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("title", nullable("string"))
                .append("url", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("previewUrl", nullable("string"))
                .append("width", new Document(BSON_TYPE, "number").append("minimum", 1))
                .append("height", new Document(BSON_TYPE, "number").append("minimum", 1));

        return new Document(BSON_TYPE, List.of("object", "null")).append(PROPERTIES, props);
    }

    public static Document accountPresenceValidator() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("hidden", bsonType("bool"))
                .append("lastSeenAt", nullable("date"))
                .append("updatedAt", bsonType("date"));

        return new Document(
                "$jsonSchema",
                objectSchema(List.of("_id", "hidden", "updatedAt"), props));
    }

    public static Document outboxEventsValidator() {
        return new Document("$jsonSchema", outboxEventsJsonSchema());
    }

    public static Document outboxEventsJsonSchema() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("eventId", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("exchange", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("routingKey", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("eventType", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("aggregateType", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("aggregateId", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("version", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("correlationId", nullable("string"))
                .append("payload", bsonType("object"))
                .append("occurredAt", bsonType("date"))
                .append(
                        "status",
                        new Document(BSON_TYPE, "string")
                                .append("enum", List.of("PENDING", "PROCESSING", "PUBLISHED", "FAILED")))
                .append("retryCount", nonNegativeNumber())
                .append("nextAttemptAt", bsonType("date"))
                .append("leaseExpiresAt", nullable("date"))
                .append("lastError", nullable("string"))
                .append("createdAt", bsonType("date"))
                .append("publishedAt", nullable("date"));

        return objectSchema(
                List.of(
                        "_id",
                        "eventId",
                        "exchange",
                        "routingKey",
                        "eventType",
                        "aggregateType",
                        "aggregateId",
                        "version",
                        "payload",
                        "occurredAt",
                        "status",
                        "retryCount",
                        "nextAttemptAt",
                        "createdAt"),
                props);
    }

    public static Document groupInviteLinksValidator() {
        return new Document("$jsonSchema", groupInviteLinksJsonSchema());
    }

    public static Document groupInviteLinksJsonSchema() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("roomId", bsonType("binData"))
                .append("projectId", nullable("binData"))
                .append("tokenHash", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("tokenPrefix", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("createdBy", bsonType("binData"))
                .append("createdAt", bsonType("date"))
                .append("expiresAt", nullable("date"))
                .append(
                        "maxUses",
                        new Document(
                                "anyOf",
                                List.of(
                                        bsonType("null"),
                                        new Document(BSON_TYPE, "number").append("minimum", 1))))
                .append("usedCount", nonNegativeNumber())
                .append(
                        "status",
                        new Document(BSON_TYPE, "string")
                                .append("enum", List.of("ACTIVE", "REVOKED", "EXPIRED", "EXHAUSTED")))
                .append("revokedAt", nullable("date"))
                .append("revokedBy", nullable("binData"));

        return objectSchema(
                List.of("_id", "roomId", "tokenHash", "tokenPrefix", "createdBy", "createdAt", "usedCount", "status"),
                props);
    }

    public static Document processedEventsValidator() {
        return new Document("$jsonSchema", processedEventsJsonSchema());
    }

    public static Document processedEventsJsonSchema() {
        Document props = new Document()
                .append("_id", bsonType("binData"))
                .append("eventId", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("consumerGroup", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("eventType", new Document(BSON_TYPE, "string").append("minLength", 1))
                .append("processedAt", bsonType("date"))
                .append("expiresAt", bsonType("date"));

        return objectSchema(
                List.of("_id", "eventId", "consumerGroup", "eventType", "processedAt", "expiresAt"),
                props);
    }

    private static List<Document> messageContentAnyOf() {
        List<Document> branches = new java.util.ArrayList<>(contentOrSharedPostAnyOf());
        branches.add(new Document("required", List.of("gif"))
                .append(
                        PROPERTIES,
                        new Document(
                                "gif",
                                new Document(BSON_TYPE, "object")
                                        .append("required", List.of("gifId", "url")))));
        return List.copyOf(branches);
    }

    private static List<Document> contentOrSharedPostAnyOf() {
        return List.of(
                new Document("required", List.of("content"))
                        .append(
                                PROPERTIES,
                                new Document("content", new Document(BSON_TYPE, "string").append("minLength", 1))),
                new Document("required", List.of("sharedPostId"))
                        .append(PROPERTIES, new Document("sharedPostId", bsonType("binData"))),
                new Document("required", List.of("attachmentIds"))
                        .append(
                                PROPERTIES,
                                new Document(
                                        "attachmentIds",
                                        new Document(BSON_TYPE, "array")
                                                .append("minItems", 1)
                                                .append("items", bsonType("binData")))));
    }

    private static List<Document> commentContentOrAttachmentAnyOf() {
        return List.of(
                new Document("required", List.of("content"))
                        .append(
                                PROPERTIES,
                                new Document("content", new Document(BSON_TYPE, "string").append("minLength", 1))),
                new Document("required", List.of("attachmentIds"))
                        .append(
                                PROPERTIES,
                                new Document(
                                        "attachmentIds",
                                        new Document(BSON_TYPE, "array")
                                                .append("minItems", 1)
                                                .append("items", bsonType("binData")))));
    }

    private static Document nullableBinDataArray() {
        return new Document(BSON_TYPE, List.of("array", "null")).append("items", bsonType("binData"));
    }

    private static Document objectSchema(List<String> required, Document properties) {
        return new Document(BSON_TYPE, "object")
                .append("required", required)
                .append(PROPERTIES, properties);
    }

    private static Document bsonType(String type) {
        return new Document(BSON_TYPE, type);
    }

    private static Document nullable(String type) {
        return new Document(BSON_TYPE, List.of(type, "null"));
    }

    private static Document nonNegativeNumber() {
        return new Document(BSON_TYPE, "number").append("minimum", 0);
    }
}
