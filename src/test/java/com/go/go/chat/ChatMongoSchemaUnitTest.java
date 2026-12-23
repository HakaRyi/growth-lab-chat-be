package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.go.go.chat.config.ChatMongoIndexInitializer;
import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import com.go.go.chat.contract.ChatSharedPostPreviewResponse;
import com.go.go.chat.contract.SharedPostStatus;
import com.go.go.chat.entities.ChatAttachmentDocument;
import com.go.go.chat.entities.ChatChannelPostDocument;
import com.go.go.chat.entities.ChatChannelPostReactionDocument;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatMessageReactionDocument;
import com.go.go.chat.entities.ChatRoomCounterDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatPostReactionType;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.service.ChatLastActivityService;
import com.go.go.chat.service.StubChatAttachmentService;
import com.go.go.chat.service.StubChatChannelPostPreviewQuery;
import com.mongodb.ConnectionString;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.mongodb.autoconfigure.MongoConnectionDetails;
import org.springframework.boot.mongodb.autoconfigure.MongoProperties;
import org.springframework.boot.mongodb.autoconfigure.PropertiesMongoConnectionDetails;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.mock.env.MockEnvironment;

class ChatMongoSchemaUnitTest {

    @Test
    void buildDirectKeyAndNormalizeNameKeyHandleValidAndInvalidInputs() {
        UUID smaller = UUID.fromString("11111111-1111-4111-8111-111111111111");
        UUID larger = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");

        String keyA = ChatRoomDocument.buildDirectKey(smaller, larger);
        String keyB = ChatRoomDocument.buildDirectKey(larger, smaller);

        assertThat(keyA).isEqualTo(keyB).isEqualTo(smaller + ":" + larger);
        assertThat(ChatRoomDocument.buildDirectKey(smaller, smaller)).isEqualTo("self:" + smaller);
        assertThatThrownBy(() -> ChatRoomDocument.buildDirectKey(null, larger))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ChatRoomDocument.buildDirectKey(smaller, null))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(ChatRoomDocument.normalizeNameKey("  Backend-Announcements  "))
                .isEqualTo("backend-announcements");
        assertThatThrownBy(() -> ChatRoomDocument.normalizeNameKey(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ChatRoomDocument.normalizeNameKey("   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void memberComputeUnreadCountClampsNegativeDifferenceToZero() {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setLastReadSeq(7L);

        assertThat(member.computeUnreadCount(10L)).isEqualTo(3L);
        assertThat(member.computeUnreadCount(7L)).isZero();
        assertThat(member.computeUnreadCount(4L)).isZero();
    }

    @Test
    void roomArchivedMessageRevokedAndPostDeletedReflectTimestamps() {
        ChatRoomDocument room = new ChatRoomDocument();
        assertThat(room.getStatus()).isEqualTo(ChatRoomStatus.ACTIVE);
        assertThat(ChatRoomStatus.values())
                .containsExactly(
                        ChatRoomStatus.ACTIVE,
                        ChatRoomStatus.PENDING_ACTIVATION,
                        ChatRoomStatus.SUSPENDED_MIN_MEMBERS,
                        ChatRoomStatus.ARCHIVED);
        assertThat(room.isArchived()).isFalse();
        room.setStatus(ChatRoomStatus.ARCHIVED);
        assertThat(room.isArchived()).isTrue();
        room.setStatus(ChatRoomStatus.ACTIVE);
        room.setArchivedAt(Instant.now());
        assertThat(room.isArchived()).isTrue();

        ChatMessageDocument message = new ChatMessageDocument();
        assertThat(message.isRevoked()).isFalse();
        message.setRevokedAt(Instant.now());
        assertThat(message.isRevoked()).isTrue();
        UUID viewerId = UUID.randomUUID();
        assertThat(message.isHiddenFor(viewerId)).isFalse();
        message.setHiddenByAccountIds(Set.of(viewerId));
        assertThat(message.isHiddenFor(viewerId)).isTrue();
        assertThat(message.isHiddenFor(UUID.randomUUID())).isFalse();
        assertThat(message.isHiddenFor(null)).isFalse();

        ChatChannelPostDocument post = new ChatChannelPostDocument();
        assertThat(post.isDeleted()).isFalse();
        post.setDeletedAt(Instant.now());
        assertThat(post.isDeleted()).isTrue();
    }

    @Test
    void documentEqualsAndHashCodeUseOnlyIdAcrossAllSixCollections() {
        UUID id = UUID.randomUUID();

        ChatRoomDocument room1 = new ChatRoomDocument();
        room1.setId(id);
        room1.setName("alpha");
        ChatRoomDocument room2 = new ChatRoomDocument();
        room2.setId(id);
        room2.setName("beta");
        assertThat(room1).isEqualTo(room2).hasSameHashCodeAs(room2);

        ChatRoomMemberDocument member1 = new ChatRoomMemberDocument();
        member1.setId(id);
        member1.setLastReadSeq(1L);
        ChatRoomMemberDocument member2 = new ChatRoomMemberDocument();
        member2.setId(id);
        member2.setLastReadSeq(9L);
        assertThat(member1).isEqualTo(member2).hasSameHashCodeAs(member2);

        ChatMessageDocument msg1 = new ChatMessageDocument();
        msg1.setId(id);
        msg1.setSeq(1L);
        ChatMessageDocument msg2 = new ChatMessageDocument();
        msg2.setId(id);
        msg2.setSeq(2L);
        assertThat(msg1).isEqualTo(msg2).hasSameHashCodeAs(msg2);

        ChatRoomCounterDocument cnt1 = new ChatRoomCounterDocument();
        cnt1.setRoomId(id);
        cnt1.setLastSeq(1L);
        ChatRoomCounterDocument cnt2 = new ChatRoomCounterDocument();
        cnt2.setRoomId(id);
        cnt2.setLastSeq(99L);
        assertThat(cnt1).isEqualTo(cnt2).hasSameHashCodeAs(cnt2);

        ChatChannelPostDocument post1 = new ChatChannelPostDocument();
        post1.setId(id);
        post1.setTitle("one");
        ChatChannelPostDocument post2 = new ChatChannelPostDocument();
        post2.setId(id);
        post2.setTitle("two");
        assertThat(post1).isEqualTo(post2).hasSameHashCodeAs(post2);

        ChatChannelPostReactionDocument react1 = new ChatChannelPostReactionDocument();
        react1.setId(id);
        react1.setReactionType(ChatPostReactionType.LIKE);
        ChatChannelPostReactionDocument react2 = new ChatChannelPostReactionDocument();
        react2.setId(id);
        react2.setReactionType(ChatPostReactionType.HEART);
        assertThat(react1).isEqualTo(react2).hasSameHashCodeAs(react2);

        ChatMessageReactionDocument msgReact1 = new ChatMessageReactionDocument();
        msgReact1.setId(id);
        msgReact1.setReactionType("LIKE");
        ChatMessageReactionDocument msgReact2 = new ChatMessageReactionDocument();
        msgReact2.setId(id);
        msgReact2.setReactionType("ANGRY");
        assertThat(msgReact1).isEqualTo(msgReact2).hasSameHashCodeAs(msgReact2);

        ChatAttachmentDocument att1 = new ChatAttachmentDocument();
        att1.setId(id);
        att1.setOriginalFilename("a.webp");
        ChatAttachmentDocument att2 = new ChatAttachmentDocument();
        att2.setId(id);
        att2.setOriginalFilename("b.webp");
        assertThat(att1).isEqualTo(att2).hasSameHashCodeAs(att2);
    }

    @Test
    void schemaDefinitionsExposeAllMandatoryIndexNamesAndValidJsonSchemas() {
        Set<String> indexNames = Set.of(
                ChatMongoSchemaDefinitions.IDX_ROOMS_DM_DIRECT_KEY,
                ChatMongoSchemaDefinitions.IDX_ROOMS_CHANNEL_NAME,
                ChatMongoSchemaDefinitions.IDX_ROOMS_PROJECT_DEFAULT,
                ChatMongoSchemaDefinitions.IDX_ROOMS_IDEMPOTENCY,
                ChatMongoSchemaDefinitions.IDX_ROOMS_PROJECT_TYPE_ARCHIVED,
                ChatMongoSchemaDefinitions.IDX_MEMBERS_ROOM_ACCOUNT,
                ChatMongoSchemaDefinitions.IDX_MEMBERS_ACCOUNT_STATUS,
                ChatMongoSchemaDefinitions.IDX_MEMBERS_ROOM_STATUS,
                ChatMongoSchemaDefinitions.IDX_MESSAGES_ROOM_SEQ,
                ChatMongoSchemaDefinitions.IDX_MESSAGES_ROOM_CLIENT_MSG,
                ChatMongoSchemaDefinitions.IDX_MESSAGES_ROOM_SEQ_DESC,
                ChatMongoSchemaDefinitions.IDX_MESSAGES_ROOM_PINNED_DESC,
                ChatMongoSchemaDefinitions.IDX_CHANNEL_POSTS_CLIENT_POST,
                ChatMongoSchemaDefinitions.IDX_CHANNEL_POSTS_CHANNEL_CREATED_DESC,
                ChatMongoSchemaDefinitions.IDX_CHANNEL_POSTS_PINNED_DESC,
                ChatMongoSchemaDefinitions.IDX_CHANNEL_POST_REACTIONS_POST_ACCOUNT,
                ChatMongoSchemaDefinitions.IDX_CHANNEL_POST_REACTIONS_POST_TYPE,
                ChatMongoSchemaDefinitions.IDX_CHANNEL_POST_COMMENTS_CLIENT_COMMENT,
                ChatMongoSchemaDefinitions.IDX_CHANNEL_POST_COMMENTS_POST_CREATED_ASC,
                ChatMongoSchemaDefinitions.IDX_MESSAGE_REACTIONS_MSG_ACCOUNT,
                ChatMongoSchemaDefinitions.IDX_MESSAGE_REACTIONS_ROOM_MSG,
                ChatMongoSchemaDefinitions.IDX_ATTACHMENTS_STORAGE_KEY,
                ChatMongoSchemaDefinitions.IDX_ATTACHMENTS_PENDING_CREATED_AT,
                ChatMongoSchemaDefinitions.IDX_ATTACHMENTS_TARGET);
        assertThat(indexNames).hasSize(24);
        assertThat(ChatEventType.values()).hasSize(33);

        Document roomsSchema = ChatMongoSchemaDefinitions.roomsValidator().get("$jsonSchema", Document.class);
        Document membersSchema = ChatMongoSchemaDefinitions.roomMembersValidator().get("$jsonSchema", Document.class);
        Document messagesSchema = ChatMongoSchemaDefinitions.messagesValidator().get("$jsonSchema", Document.class);
        Document countersSchema = ChatMongoSchemaDefinitions.countersValidator().get("$jsonSchema", Document.class);
        Document postsSchema = ChatMongoSchemaDefinitions.channelPostsValidator().get("$jsonSchema", Document.class);
        Document reactionsSchema =
                ChatMongoSchemaDefinitions.channelPostReactionsValidator().get("$jsonSchema", Document.class);
        Document commentsSchema =
                ChatMongoSchemaDefinitions.channelPostCommentsValidator().get("$jsonSchema", Document.class);
        assertThat(commentsSchema.getList("required", String.class))
                .contains("_id", "postId", "channelId", "authorAccountId", "clientCommentId", "createdAt");
        assertThat(commentsSchema.getList("anyOf", Document.class)).hasSize(2);
        assertThat(commentsSchema.get("properties", Document.class))
                .containsKeys("parentCommentId", "replyToCommentId", "replyToAccountId", "attachmentIds", "reactions");
        Document messageReactionsSchema =
                ChatMongoSchemaDefinitions.messageReactionsValidator().get("$jsonSchema", Document.class);
        Document attachmentsSchema =
                ChatMongoSchemaDefinitions.attachmentsValidator().get("$jsonSchema", Document.class);
        assertThat(attachmentsSchema.getList("required", String.class))
                .containsExactly(
                        "_id",
                        "roomId",
                        "uploaderAccountId",
                        "storageKey",
                        "originalFilename",
                        "contentType",
                        "mediaKind",
                        "sizeBytes",
                        "status",
                        "createdAt");

        assertThat(roomsSchema.getList("required", String.class))
                .containsExactly(
                        "_id", "roomType", "isDefault", "requireApproval", "lastSeq", "createdBy", "createdAt", "updatedAt")
                .doesNotContain("status");
        assertThat(roomsSchema.get("properties", Document.class)).containsKeys("nameKey", "isDefault", "status", "lastActivity");
        assertThat(roomsSchema.get("properties", Document.class)).doesNotContainKey("sourceGroupId");

        assertThat(membersSchema.getList("required", String.class))
                .containsExactly("_id", "roomId", "accountId", "roomRole", "status", "addedBy", "lastReadSeq")
                .doesNotContain("visibleFromSeq");
        assertThat(membersSchema.get("properties", Document.class)).containsKeys("visibleFromSeq", "muted");
        assertThat(messagesSchema.getList("required", String.class))
                .containsExactly("_id", "roomId", "senderAccountId", "seq", "clientMessageId", "createdAt");
        assertThat(messagesSchema.get("properties", Document.class))
                .containsKeys(
                        "systemEventType",
                        "systemTargetAccountId",
                        "hiddenByAccountIds",
                        "attachmentIds",
                        "gif",
                        "mentionedAccountIds",
                        "mentionAll",
                        "pinnedAt",
                        "pinnedBy");
        assertThat(messagesSchema.getList("anyOf", Document.class)).hasSize(4);
        assertThat(countersSchema.getList("required", String.class)).containsExactly("_id", "lastSeq");

        assertThat(postsSchema.getList("required", String.class))
                .containsExactly(
                        "_id",
                        "channelId",
                        "authorAccountId",
                        "clientPostId",
                        "postCategory",
                        "createdAt");
        assertThat(postsSchema.get("properties", Document.class)
                        .get("projectId", Document.class)
                        .getList("bsonType", String.class))
                .containsExactly("binData", "null");
        assertThat(postsSchema.getList("anyOf", Document.class)).hasSize(3);
        assertThat(postsSchema.get("properties", Document.class))
                .containsKeys("attachmentIds", "mentionedAccountIds", "mentionAll", "pinnedAt", "pinnedBy");
        assertThat(postsSchema
                        .get("properties", Document.class)
                        .get("postCategory", Document.class)
                        .getList("enum", String.class))
                .containsExactly("ANNOUNCEMENT", "GENERAL");

        assertThat(reactionsSchema.getList("required", String.class))
                .containsExactly(
                        "_id",
                        "postId",
                        "channelId",
                        "accountId",
                        "reactionType",
                        "createdAt",
                        "updatedAt");
        assertThat(reactionsSchema.get("properties", Document.class)
                        .get("projectId", Document.class)
                        .getList("bsonType", String.class))
                .containsExactly("binData", "null");
        assertThat(reactionsSchema
                        .get("properties", Document.class)
                        .get("reactionType", Document.class)
                        .getList("enum", String.class))
                .containsExactly("LIKE", "HEART", "LAUGH", "WOW", "SAD", "ANGRY");

        assertThat(messageReactionsSchema.getList("required", String.class))
                .containsExactly("_id", "roomId", "messageId", "accountId", "reactionType", "createdAt", "updatedAt");
        Document messageReactionTypeSchema = messageReactionsSchema
                .get("properties", Document.class)
                .get("reactionType", Document.class);
        assertThat(messageReactionTypeSchema.getString("bsonType")).isEqualTo("string");
        assertThat(messageReactionTypeSchema.getInteger("minLength")).isEqualTo(1);
        assertThat(messageReactionTypeSchema.getInteger("maxLength")).isEqualTo(32);

        assertThat(ChatMongoSchemaDefinitions.dmDirectKeyPartialFilter().getString("roomType")).isEqualTo("DM");
        assertThat(ChatMongoSchemaDefinitions.channelNamePartialFilter()
                        .get("nameKey", Document.class)
                        .getString("$type"))
                .isEqualTo("string");
        assertThat(ChatMongoSchemaDefinitions.channelNamePartialFilter()
                        .get("projectId", Document.class)
                        .getString("$type"))
                .isEqualTo("binData");
        assertThat(ChatMongoSchemaDefinitions.projectDefaultChannelPartialFilter().getBoolean("isDefault")).isTrue();
        assertThat(ChatMongoSchemaDefinitions.projectDefaultChannelPartialFilter()
                        .get("projectId", Document.class)
                        .getString("$type"))
                .isEqualTo("binData");
        assertThat(ChatMongoSchemaDefinitions.roomIdempotencyPartialFilter()
                        .get("idempotencyKey", Document.class)
                        .getString("$type"))
                .isEqualTo("string");
        assertThat(messagesSchema
                        .get("properties", Document.class)
                        .get("seq", Document.class)
                        .getInteger("minimum"))
                .isEqualTo(1);
    }

    @Test
    void stubPostPreviewQueryReturnsUnavailablePreviewsAndHandlesEmptyInput() {
        StubChatChannelPostPreviewQuery stub = new StubChatChannelPostPreviewQuery();
        UUID viewerId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();

        assertThat(stub.resolvePreviews(null, viewerId)).isEmpty();
        assertThat(stub.resolvePreviews(Set.of(), viewerId)).isEmpty();

        Map<UUID, ChatSharedPostPreviewResponse> resolved = stub.resolvePreviews(Set.of(postId), viewerId);
        assertThat(resolved).containsKey(postId);
        ChatSharedPostPreviewResponse preview = resolved.get(postId);
        assertThat(preview.postId()).isEqualTo(postId);
        assertThat(preview.status()).isEqualTo(SharedPostStatus.UNAVAILABLE);
        assertThat(preview.title()).isNull();
        assertThat(preview.contentPreview()).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void indexInitializerSkipsUnconfiguredTestProfileAndRunsWhenConfigured() {
        MongoProperties props = new MongoProperties();
        PropertiesMongoConnectionDetails defaultDetails =
                new PropertiesMongoConnectionDetails(props, mock(SslBundles.class));
        MongoConnectionDetails serviceConnectionDetails =
                () -> new ConnectionString("mongodb://localhost:27017/testdb");

        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        ObjectProvider<MongoTemplate> templateProvider = mock(ObjectProvider.class);
        when(templateProvider.getIfAvailable()).thenReturn(mongoTemplate);

        ObjectProvider<MongoConnectionDetails> defaultDetailsProvider = mock(ObjectProvider.class);
        when(defaultDetailsProvider.getIfAvailable()).thenReturn(defaultDetails);

        MockEnvironment testWithoutMongo = new MockEnvironment().withProperty("spring.profiles.active", "test");
        ChatMongoIndexInitializer skippedInitializer =
                new ChatMongoIndexInitializer(templateProvider, defaultDetailsProvider, testWithoutMongo);
        assertThat(skippedInitializer.shouldInitialize()).isFalse();
        skippedInitializer.afterSingletonsInstantiated();
        verifyNoInteractions(mongoTemplate);

        ObjectProvider<MongoConnectionDetails> containerDetailsProvider = mock(ObjectProvider.class);
        when(containerDetailsProvider.getIfAvailable()).thenReturn(serviceConnectionDetails);
        ChatMongoIndexInitializer serviceConnectionInitializer =
                new ChatMongoIndexInitializer(templateProvider, containerDetailsProvider, testWithoutMongo);
        assertThat(serviceConnectionInitializer.shouldInitialize()).isTrue();

        MockEnvironment testWithExplicitUri = new MockEnvironment()
                .withProperty("spring.profiles.active", "test")
                .withProperty("spring.mongodb.uri", "mongodb://localhost:27017/growth_lab_chat");
        ChatMongoIndexInitializer explicitUriInitializer =
                new ChatMongoIndexInitializer(templateProvider, defaultDetailsProvider, testWithExplicitUri);
        assertThat(explicitUriInitializer.shouldInitialize()).isTrue();

        MockEnvironment devEnv = new MockEnvironment().withProperty("spring.profiles.active", "dev");
        ChatMongoIndexInitializer devInitializer =
                new ChatMongoIndexInitializer(templateProvider, defaultDetailsProvider, devEnv);
        assertThat(devInitializer.shouldInitialize()).isTrue();
    }

    @Test
    void roomLastActivityHelperNormalizesTruncatesAndFlagsSharedPosts() {
        UUID sourceId = UUID.randomUUID();
        UUID senderId = UUID.randomUUID();
        Instant now = Instant.now();

        ChatRoomDocument.LastActivity postActivity = ChatLastActivityService.createLastActivity(
                sourceId, "POST", senderId, "  Sprint   3  ", "  Noi\ndung   moi ", false, now);
        assertThat(postActivity.getKind()).isEqualTo("POST");
        assertThat(postActivity.getPreviewText()).isEqualTo("Sprint 3: Noi dung moi");

        ChatRoomDocument.LastActivity sharedActivity = ChatLastActivityService.createLastActivity(
                sourceId, "MESSAGE", senderId, null, "   ", true, now);
        assertThat(sharedActivity.getKind()).isEqualTo("SHARED_POST");
        assertThat(sharedActivity.getPreviewText()).isNull();

        String longText = "a".repeat(300);
        ChatRoomDocument.LastActivity truncated = ChatLastActivityService.createLastActivity(
                sourceId, "MESSAGE", senderId, null, longText, false, now);
        assertThat(truncated.getPreviewText()).hasSize(240).endsWith("...");
    }

    @Test
    void stubAttachmentServiceHandlesEmptyReadsAndRejectsUploadBeforeS3Impl() {
        StubChatAttachmentService stub = new StubChatAttachmentService();
        UUID roomId = UUID.randomUUID();
        UUID callerId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();

        assertThat(stub.attachToTarget(roomId, callerId, null, postId, List.of())).isEmpty();
        assertThat(stub.findSummariesByTargets(null, List.of(postId))).isEmpty();
        assertThatThrownBy(() -> stub.attachToTarget(roomId, callerId, null, postId, List.of(UUID.randomUUID())))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void accountPresenceValidatorRequiresIdHiddenAndUpdatedAt() {
        Document jsonSchema =
                ChatMongoSchemaDefinitions.accountPresenceValidator().get("$jsonSchema", Document.class);
        assertThat(jsonSchema).isNotNull();
        @SuppressWarnings("unchecked")
        List<String> required = jsonSchema.getList("required", String.class);
        assertThat(required).containsExactlyInAnyOrder("_id", "hidden", "updatedAt");
        Document properties = jsonSchema.get("properties", Document.class);
        assertThat(properties.keySet()).contains("lastSeenAt");
    }
}
