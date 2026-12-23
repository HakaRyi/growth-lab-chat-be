package com.go.go.chat.service;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatAttachmentSummaryResponse;
import com.go.go.chat.contract.ChatChannelPostPreviewQuery;
import com.go.go.chat.contract.ChatNotificationRequestedEvent;
import com.go.go.chat.contract.ChatPostCategory;
import com.go.go.chat.contract.ChatSharedPostPreviewResponse;
import com.go.go.chat.dto.ChatChannelPostCommentCreateRequest;
import com.go.go.chat.dto.ChatChannelPostCommentReactionResponse;
import com.go.go.chat.dto.ChatChannelPostCommentResponse;
import com.go.go.chat.dto.ChatChannelPostCommentUpdateRequest;
import com.go.go.chat.dto.ChatChannelPostCreateRequest;
import com.go.go.chat.dto.ChatChannelPostPageResponse;
import com.go.go.chat.dto.ChatChannelPostReactionRequest;
import com.go.go.chat.dto.ChatChannelPostReactionResponse;
import com.go.go.chat.dto.ChatChannelPostResponse;
import com.go.go.chat.dto.ChatChannelPostScheduleRequest;
import com.go.go.chat.dto.ChatChannelPostShareRequest;
import com.go.go.chat.dto.ChatChannelPostShareResponse;
import com.go.go.chat.dto.ChatChannelPostUpdateRequest;
import com.go.go.chat.entities.ChatChannelPostCommentDocument;
import com.go.go.chat.entities.ChatChannelPostDocument;
import com.go.go.chat.entities.ChatChannelPostReactionDocument;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import com.go.go.chat.enums.ChatChannelPostStatus;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatPostReactionType;
import com.go.go.chat.enums.ChatRateLimitAction;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.messaging.ChatMessagingConventions;
import com.go.go.chat.policy.ChannelAccessPolicy;
import com.go.go.chat.policy.ChannelAccessPolicy.AuthorizedChannelContext;
import com.go.go.chat.policy.ChatChannelPostHtmlSanitizer;
import com.go.go.chat.policy.ChatChannelPostHtmlSanitizer.SanitizedRichText;
import com.go.go.chat.policy.ChatChannelPostValidator.ValidatedPostFields;
import com.go.go.chat.policy.ChatChannelPostValidatorImpl;
import com.go.go.chat.policy.ChatChannelPostValidatorImpl.PostCursor;
import com.go.go.chat.repository.ChatChannelPostCommentRepository;
import com.go.go.chat.repository.ChatChannelPostReactionRepository;
import com.go.go.chat.repository.ChatChannelPostRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.ErrorCode;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.common.authorization.ProjectAccessService.ProjectAccessSnapshot;
import com.go.go.common.messaging.EventEnvelope;
import com.go.go.exception.AppException;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.ResourceNotFoundException;
import com.go.go.project.enums.ProjectRole;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

/** Implements Channel bulletin posts, cursor pagination, reactions, and post sharing ({@code F05}). */
@Slf4j
@Service
public class ChatChannelPostServiceImpl implements ChatChannelPostService {

    private static final int MAX_COMMENT_CODE_POINTS = 2000;
    private static final int MAX_COMMENT_ATTACHMENTS = 1;
    private static final int MAX_CHANNEL_POST_ATTACHMENTS = 10;
    private static final int MAX_PINNED_POSTS_PER_CHANNEL = 5;
    private static final int MAX_NOTIFICATION_PREVIEW_CHARS = 160;
    private static final long MANUAL_PUBLISH_LEASE_SECONDS = 60L;
    private static final List<ChatChannelPostStatus> UNPUBLISHED_STATUSES = List.of(
            ChatChannelPostStatus.DRAFT,
            ChatChannelPostStatus.SCHEDULED,
            ChatChannelPostStatus.ACTION_REQUIRED,
            ChatChannelPostStatus.PUBLISH_FAILED);

    private final ChannelAccessPolicy channelAccessPolicy;
    private final ChatChannelPostValidatorImpl postValidator;
    private final ChatChannelPostPreviewQuery previewQuery;
    private final AccountQueryService accountQueryService;
    private final ProjectAccessService projectAccessService;
    private final ChatRoomRepository roomRepository;
    private final ChatRoomMemberRepository memberRepository;
    private final ChatChannelPostRepository postRepository;
    private final ChatChannelPostReactionRepository reactionRepository;
    private final ChatChannelPostCommentRepository commentRepository;
    private final ChatMessageRepository messageRepository;
    private final ChatRoomSequenceRepository sequenceRepository;
    private final ChatLastActivityService lastActivityService;
    private final ChatRealtimePublisher realtimePublisher;
    private final ChatMetrics chatMetrics;
    private final ChatAttachmentService attachmentService;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final ChatOutboxService chatOutboxService;
    private final ChatChannelPostHtmlSanitizer htmlSanitizer;
    private final ObjectProvider<ChatRateLimitService> chatRateLimitServiceProvider;

    public ChatChannelPostServiceImpl(
            ChannelAccessPolicy channelAccessPolicy,
            ChatChannelPostValidatorImpl postValidator,
            ChatChannelPostPreviewQuery previewQuery,
            AccountQueryService accountQueryService,
            ProjectAccessService projectAccessService,
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatChannelPostRepository postRepository,
            ChatChannelPostReactionRepository reactionRepository,
            ChatChannelPostCommentRepository commentRepository,
            ChatMessageRepository messageRepository,
            ChatRoomSequenceRepository sequenceRepository,
            ChatLastActivityService lastActivityService,
            ChatRealtimePublisher realtimePublisher,
            ChatMetrics chatMetrics) {
        this(
                channelAccessPolicy,
                postValidator,
                previewQuery,
                accountQueryService,
                projectAccessService,
                roomRepository,
                memberRepository,
                postRepository,
                reactionRepository,
                commentRepository,
                messageRepository,
                sequenceRepository,
                lastActivityService,
                realtimePublisher,
                chatMetrics,
                null,
                null,
                null,
                new ChatChannelPostHtmlSanitizer(),
                null);
    }

    public ChatChannelPostServiceImpl(
            ChannelAccessPolicy channelAccessPolicy,
            ChatChannelPostValidatorImpl postValidator,
            ChatChannelPostPreviewQuery previewQuery,
            AccountQueryService accountQueryService,
            ProjectAccessService projectAccessService,
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatChannelPostRepository postRepository,
            ChatChannelPostReactionRepository reactionRepository,
            ChatChannelPostCommentRepository commentRepository,
            ChatMessageRepository messageRepository,
            ChatRoomSequenceRepository sequenceRepository,
            ChatLastActivityService lastActivityService,
            ChatRealtimePublisher realtimePublisher,
            ChatMetrics chatMetrics,
            ChatAttachmentService attachmentService,
            ApplicationEventPublisher applicationEventPublisher) {
        this(
                channelAccessPolicy,
                postValidator,
                previewQuery,
                accountQueryService,
                projectAccessService,
                roomRepository,
                memberRepository,
                postRepository,
                reactionRepository,
                commentRepository,
                messageRepository,
                sequenceRepository,
                lastActivityService,
                realtimePublisher,
                chatMetrics,
                attachmentService,
                applicationEventPublisher,
                null,
                new ChatChannelPostHtmlSanitizer(),
                null);
    }

    public ChatChannelPostServiceImpl(
            ChannelAccessPolicy channelAccessPolicy,
            ChatChannelPostValidatorImpl postValidator,
            ChatChannelPostPreviewQuery previewQuery,
            AccountQueryService accountQueryService,
            ProjectAccessService projectAccessService,
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatChannelPostRepository postRepository,
            ChatChannelPostReactionRepository reactionRepository,
            ChatChannelPostCommentRepository commentRepository,
            ChatMessageRepository messageRepository,
            ChatRoomSequenceRepository sequenceRepository,
            ChatLastActivityService lastActivityService,
            ChatRealtimePublisher realtimePublisher,
            ChatMetrics chatMetrics,
            ChatAttachmentService attachmentService,
            ApplicationEventPublisher applicationEventPublisher,
            ChatOutboxService chatOutboxService,
            ChatChannelPostHtmlSanitizer htmlSanitizer) {
        this(
                channelAccessPolicy,
                postValidator,
                previewQuery,
                accountQueryService,
                projectAccessService,
                roomRepository,
                memberRepository,
                postRepository,
                reactionRepository,
                commentRepository,
                messageRepository,
                sequenceRepository,
                lastActivityService,
                realtimePublisher,
                chatMetrics,
                attachmentService,
                applicationEventPublisher,
                chatOutboxService,
                htmlSanitizer,
                null);
    }

    @Autowired
    public ChatChannelPostServiceImpl(
            ChannelAccessPolicy channelAccessPolicy,
            ChatChannelPostValidatorImpl postValidator,
            ChatChannelPostPreviewQuery previewQuery,
            AccountQueryService accountQueryService,
            ProjectAccessService projectAccessService,
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatChannelPostRepository postRepository,
            ChatChannelPostReactionRepository reactionRepository,
            ChatChannelPostCommentRepository commentRepository,
            ChatMessageRepository messageRepository,
            ChatRoomSequenceRepository sequenceRepository,
            ChatLastActivityService lastActivityService,
            ChatRealtimePublisher realtimePublisher,
            ChatMetrics chatMetrics,
            ChatAttachmentService attachmentService,
            ApplicationEventPublisher applicationEventPublisher,
            ChatOutboxService chatOutboxService,
            ChatChannelPostHtmlSanitizer htmlSanitizer,
            ObjectProvider<ChatRateLimitService> chatRateLimitServiceProvider) {
        this.channelAccessPolicy = channelAccessPolicy;
        this.postValidator = postValidator;
        this.previewQuery = previewQuery;
        this.accountQueryService = accountQueryService;
        this.projectAccessService = projectAccessService;
        this.roomRepository = roomRepository;
        this.memberRepository = memberRepository;
        this.postRepository = postRepository;
        this.reactionRepository = reactionRepository;
        this.commentRepository = commentRepository;
        this.messageRepository = messageRepository;
        this.sequenceRepository = sequenceRepository;
        this.lastActivityService = lastActivityService;
        this.realtimePublisher = realtimePublisher;
        this.chatMetrics = chatMetrics;
        this.attachmentService = attachmentService;
        this.applicationEventPublisher = applicationEventPublisher;
        this.chatOutboxService = chatOutboxService;
        this.htmlSanitizer = htmlSanitizer != null ? htmlSanitizer : new ChatChannelPostHtmlSanitizer();
        this.chatRateLimitServiceProvider = chatRateLimitServiceProvider;
    }

    @Override
    public PostCreateResult createProjectPost(
            UUID projectId, UUID channelId, UUID callerAccountId, ChatChannelPostCreateRequest request) {
        ChatRateLimitService.enforceIfAvailable(
                chatRateLimitServiceProvider, ChatRateLimitAction.CHANNEL_POST_CREATE, callerAccountId);
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        return createPostInternal(ctx, callerAccountId, request);
    }

    @Override
    public ChatChannelPostPageResponse listProjectPosts(
            UUID projectId, UUID channelId, UUID callerAccountId, String beforeCursor, Integer size) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, false);
        return listPostsInternal(ctx.room(), callerAccountId, beforeCursor, size);
    }

    @Override
    public ChatChannelPostResponse getProjectPost(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, false);
        return getPostInternal(ctx, postId, callerAccountId);
    }

    @Override
    public ChatChannelPostResponse updateProjectPost(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostUpdateRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        return updatePostInternal(ctx, postId, callerAccountId, request);
    }

    @Override
    public ChatChannelPostResponse deleteProjectPost(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        return deletePostInternal(ctx, postId, callerAccountId);
    }

    @Override
    public ChatChannelPostReactionResponse upsertProjectPostReaction(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostReactionRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        return upsertReactionInternal(ctx, postId, callerAccountId, request);
    }

    @Override
    public void removeProjectPostReaction(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        removeReactionInternal(ctx, postId, callerAccountId);
    }

    @Override
    public PostShareResult shareProjectPost(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostShareRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        return sharePostInternal(ctx, postId, callerAccountId, request);
    }

    @Override
    public PostCreateResult createGlobalPost(
            UUID channelId, UUID callerAccountId, ChatChannelPostCreateRequest request) {
        ChatRateLimitService.enforceIfAvailable(
                chatRateLimitServiceProvider, ChatRateLimitAction.CHANNEL_POST_CREATE, callerAccountId);
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        return createPostInternal(ctx, callerAccountId, request);
    }

    @Override
    public ChatChannelPostPageResponse listGlobalPosts(
            UUID channelId, UUID callerAccountId, String beforeCursor, Integer size) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, false);
        return listPostsInternal(ctx.room(), callerAccountId, beforeCursor, size);
    }

    @Override
    public ChatChannelPostResponse getGlobalPost(UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, false);
        return getPostInternal(ctx, postId, callerAccountId);
    }

    @Override
    public ChatChannelPostResponse updateGlobalPost(
            UUID channelId, UUID postId, UUID callerAccountId, ChatChannelPostUpdateRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        return updatePostInternal(ctx, postId, callerAccountId, request);
    }

    @Override
    public ChatChannelPostResponse deleteGlobalPost(UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        return deletePostInternal(ctx, postId, callerAccountId);
    }

    @Override
    public ChatChannelPostReactionResponse upsertGlobalPostReaction(
            UUID channelId, UUID postId, UUID callerAccountId, ChatChannelPostReactionRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        return upsertReactionInternal(ctx, postId, callerAccountId, request);
    }

    @Override
    public void removeGlobalPostReaction(UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        removeReactionInternal(ctx, postId, callerAccountId);
    }

    @Override
    public PostShareResult shareGlobalPost(
            UUID channelId, UUID postId, UUID callerAccountId, ChatChannelPostShareRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        return sharePostInternal(ctx, postId, callerAccountId, request);
    }

    @Override
    public List<ChatChannelPostCommentResponse> listProjectPostComments(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, false);
        return listCommentsInternal(ctx.room(), postId, callerAccountId);
    }

    @Override
    public CommentCreateResult createProjectPostComment(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostCommentCreateRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        return createCommentInternal(ctx, postId, callerAccountId, request);
    }

    @Override
    public ChatChannelPostCommentResponse updateProjectPostComment(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID commentId,
            UUID callerAccountId,
            ChatChannelPostCommentUpdateRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        return updateCommentInternal(ctx, postId, commentId, callerAccountId, request);
    }

    @Override
    public void deleteProjectPostComment(
            UUID projectId, UUID channelId, UUID postId, UUID commentId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        deleteCommentInternal(ctx, postId, commentId, callerAccountId, true);
    }

    @Override
    public List<ChatChannelPostCommentResponse> listGlobalPostComments(
            UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, false);
        return listCommentsInternal(ctx.room(), postId, callerAccountId);
    }

    @Override
    public CommentCreateResult createGlobalPostComment(
            UUID channelId, UUID postId, UUID callerAccountId, ChatChannelPostCommentCreateRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        return createCommentInternal(ctx, postId, callerAccountId, request);
    }

    @Override
    public ChatChannelPostCommentResponse updateGlobalPostComment(
            UUID channelId,
            UUID postId,
            UUID commentId,
            UUID callerAccountId,
            ChatChannelPostCommentUpdateRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        return updateCommentInternal(ctx, postId, commentId, callerAccountId, request);
    }

    @Override
    public void deleteGlobalPostComment(
            UUID channelId, UUID postId, UUID commentId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        deleteCommentInternal(ctx, postId, commentId, callerAccountId, false);
    }

    @Override
    public ChatChannelPostCommentReactionResponse upsertProjectPostCommentReaction(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID commentId,
            UUID callerAccountId,
            ChatChannelPostReactionRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        return upsertCommentReactionInternal(ctx, postId, commentId, callerAccountId, request);
    }

    @Override
    public void removeProjectPostCommentReaction(
            UUID projectId, UUID channelId, UUID postId, UUID commentId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        removeCommentReactionInternal(ctx, postId, commentId, callerAccountId);
    }

    @Override
    public ChatChannelPostCommentReactionResponse upsertGlobalPostCommentReaction(
            UUID channelId,
            UUID postId,
            UUID commentId,
            UUID callerAccountId,
            ChatChannelPostReactionRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        return upsertCommentReactionInternal(ctx, postId, commentId, callerAccountId, request);
    }

    @Override
    public void removeGlobalPostCommentReaction(
            UUID channelId, UUID postId, UUID commentId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        removeCommentReactionInternal(ctx, postId, commentId, callerAccountId);
    }

    @Override
    public List<ChatChannelPostResponse> searchProjectChannelPosts(
            UUID projectId, UUID channelId, UUID callerAccountId, String query, Integer limit) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, false);
        return searchPostsInternal(ctx.room(), callerAccountId, query, limit);
    }

    @Override
    public List<ChatChannelPostResponse> searchGlobalChannelPosts(
            UUID channelId, UUID callerAccountId, String query, Integer limit) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, false);
        return searchPostsInternal(ctx.room(), callerAccountId, query, limit);
    }

    @Override
    public List<ChatChannelPostResponse> listPinnedProjectChannelPosts(
            UUID projectId, UUID channelId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, false);
        return listPinnedPostsInternal(ctx.room(), callerAccountId);
    }

    @Override
    public List<ChatChannelPostResponse> listPinnedGlobalChannelPosts(UUID channelId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, false);
        return listPinnedPostsInternal(ctx.room(), callerAccountId);
    }

    @Override
    public ChatChannelPostResponse pinProjectChannelPost(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelOwner(projectId, channelId, callerAccountId, true, false);
        return pinPostInternal(ctx, postId, callerAccountId);
    }

    @Override
    public ChatChannelPostResponse pinGlobalChannelPost(UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelAdmin(channelId, callerAccountId, true, false);
        return pinPostInternal(ctx, postId, callerAccountId);
    }

    @Override
    public ChatChannelPostResponse unpinProjectChannelPost(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelOwner(projectId, channelId, callerAccountId, true, false);
        return unpinPostInternal(ctx, postId, callerAccountId);
    }

    @Override
    public ChatChannelPostResponse unpinGlobalChannelPost(UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelAdmin(channelId, callerAccountId, true, false);
        return unpinPostInternal(ctx, postId, callerAccountId);
    }

    @Override
    public List<ChatChannelPostResponse> listProjectDraftPosts(
            UUID projectId, UUID channelId, UUID callerAccountId, ChatChannelPostStatus statusFilter) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, false);
        return listDraftPostsInternal(ctx, callerAccountId, statusFilter);
    }

    @Override
    public List<ChatChannelPostResponse> listGlobalDraftPosts(
            UUID channelId, UUID callerAccountId, ChatChannelPostStatus statusFilter) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, false);
        return listDraftPostsInternal(ctx, callerAccountId, statusFilter);
    }

    @Override
    public ChatChannelPostResponse scheduleProjectPost(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostScheduleRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        return schedulePostInternal(ctx, postId, callerAccountId, request);
    }

    @Override
    public ChatChannelPostResponse scheduleGlobalPost(
            UUID channelId, UUID postId, UUID callerAccountId, ChatChannelPostScheduleRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        return schedulePostInternal(ctx, postId, callerAccountId, request);
    }

    @Override
    public ChatChannelPostResponse cancelProjectPostSchedule(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        return cancelScheduleInternal(ctx, postId, callerAccountId);
    }

    @Override
    public ChatChannelPostResponse cancelGlobalPostSchedule(UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        return cancelScheduleInternal(ctx, postId, callerAccountId);
    }

    @Override
    public ChatChannelPostResponse publishProjectDraftPost(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        return publishDraftInternal(ctx, postId, callerAccountId);
    }

    @Override
    public ChatChannelPostResponse publishGlobalDraftPost(UUID channelId, UUID postId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        return publishDraftInternal(ctx, postId, callerAccountId);
    }

    @Override
    public ChatChannelPostDocument completeScheduledPublication(
            ChatRoomDocument room, ChatChannelPostDocument claimedPost) {
        Instant now = Instant.now();
        claimedPost.setPublicationStatus(ChatChannelPostStatus.PUBLISHED);
        claimedPost.setPublishedAt(now);
        claimedPost.setCreatedAt(now);
        claimedPost.setPublishLeaseExpiresAt(null);
        claimedPost.setNextPublishAttemptAt(null);
        claimedPost.setPublishFailureReason(null);

        List<ChatRoomMemberDocument> activeMembers =
                memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(room.getId(), ChatMemberStatus.ACTIVE);
        List<ChatAttachmentSummaryResponse> attachedSummaries = List.of();
        if (claimedPost.getAttachmentIds() != null
                && !claimedPost.getAttachmentIds().isEmpty()
                && attachmentService != null) {
            attachedSummaries = attachmentService
                    .findSummariesByTargets(ChatAttachmentTargetType.CHANNEL_POST, Set.of(claimedPost.getId()))
                    .getOrDefault(claimedPost.getId(), List.of());
        }

        ChatChannelPostDocument saved = persistPostWithOutbox(claimedPost, room, attachedSummaries.size());
        publishPostCreatedSideEffects(
                room, saved, saved.getAuthorAccountId(), activeMembers, attachedSummaries, now);
        return saved;
    }

    private PostCreateResult createPostInternal(
            AuthorizedChannelContext ctx, UUID callerAccountId, ChatChannelPostCreateRequest request) {
        rejectViewerWrite(ctx, "VIEWER cannot publish posts in a channel");

        ChatRoomDocument room = ctx.room();
        Optional<ChatChannelPostDocument> existingOpt =
                postRepository.findByChannelIdAndClientPostId(room.getId(), request.clientPostId());
        if (existingOpt.isPresent()) {
            return new PostCreateResult(buildPostResponse(existingOpt.get(), callerAccountId), false);
        }

        List<UUID> rawAttachmentIds = request.attachmentIds() == null
                ? List.of()
                : request.attachmentIds().stream().filter(Objects::nonNull).distinct().toList();
        boolean hasAttachments = !rawAttachmentIds.isEmpty();
        if (rawAttachmentIds.size() > MAX_CHANNEL_POST_ATTACHMENTS) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_SIZE_EXCEEDED,
                    "A channel post can have at most " + MAX_CHANNEL_POST_ATTACHMENTS + " attachments");
        }

        ValidatedPostFields fields = postValidator.validatePostFields(request.title(), request.postCategory());
        ResolvedPostContent resolvedContent =
                resolvePostContent(request.content(), request.contentHtml(), hasAttachments);
        String normalizedContent = resolvedContent.plainText();

        List<ChatRoomMemberDocument> activeMembers =
                memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(room.getId(), ChatMemberStatus.ACTIVE);
        List<UUID> normalizedMentions = normalizeMentionedAccountIds(
                callerAccountId, request.mentionedAccountIds(), activeMembers);

        UUID newPostId = UUID.randomUUID();
        List<ChatAttachmentSummaryResponse> attachedSummaries = List.of();
        if (hasAttachments) {
            if (attachmentService == null) {
                throw new UnsupportedOperationException("Chat attachment service is not configured");
            }
            attachedSummaries = attachmentService.attachToTarget(
                    room.getId(),
                    callerAccountId,
                    ChatAttachmentTargetType.CHANNEL_POST,
                    newPostId,
                    rawAttachmentIds);
        }

        ChatChannelPostStatus targetStatus = resolveTargetCreateStatus(request.publicationStatus());
        ValidatedSchedule schedule = targetStatus == ChatChannelPostStatus.SCHEDULED
                ? validateScheduleInput(request.scheduledAt(), request.scheduleTimezone())
                : null;

        Instant now = Instant.now();
        ChatChannelPostDocument post = new ChatChannelPostDocument();
        post.setId(newPostId);
        post.setChannelId(room.getId());
        post.setProjectId(room.getProjectId());
        post.setAuthorAccountId(callerAccountId);
        post.setClientPostId(request.clientPostId());
        post.setTitle(fields.normalizedTitle());
        post.setPostCategory(fields.category());
        post.setContent(normalizedContent);
        post.setContentHtml(resolvedContent.cleanHtml());
        post.setAttachmentIds(
                attachedSummaries.stream().map(ChatAttachmentSummaryResponse::attachmentId).toList());
        post.setMentionedAccountIds(normalizedMentions);
        post.setMentionAll(request.isMentionAllEnabled());
        post.setCreatedAt(now);
        post.setPublicationStatus(targetStatus);
        if (schedule != null) {
            post.setScheduledAt(schedule.scheduledAt());
            post.setScheduleTimezone(schedule.timezone());
            post.setNextPublishAttemptAt(schedule.scheduledAt());
        } else if (targetStatus == ChatChannelPostStatus.PUBLISHED) {
            post.setPublishedAt(now);
        } else if (StringUtils.hasText(request.scheduleTimezone())) {
            post.setScheduleTimezone(validateScheduleTimezone(request.scheduleTimezone()));
        }

        ChatChannelPostDocument saved;
        try {
            saved = targetStatus == ChatChannelPostStatus.PUBLISHED
                    ? persistPostWithOutbox(post, room, attachedSummaries.size())
                    : postRepository.save(post);
        } catch (DuplicateKeyException ex) {
            ChatChannelPostDocument retryExisting = postRepository
                    .findByChannelIdAndClientPostId(room.getId(), request.clientPostId())
                    .orElseThrow(() -> ex);
            return new PostCreateResult(buildPostResponse(retryExisting, callerAccountId), false);
        }

        if (targetStatus == ChatChannelPostStatus.PUBLISHED) {
            publishPostCreatedSideEffects(room, saved, callerAccountId, activeMembers, attachedSummaries, now);
        }
        return new PostCreateResult(buildPostResponse(saved, callerAccountId), true);
    }

    private void publishPostCreatedSideEffects(
            ChatRoomDocument room,
            ChatChannelPostDocument saved,
            UUID authorAccountId,
            List<ChatRoomMemberDocument> activeMembers,
            List<ChatAttachmentSummaryResponse> attachedSummaries,
            Instant occurredAt) {
        long seq = sequenceRepository.nextSequence(room.getId());
        sequenceRepository.advanceRoomLastSeq(room.getId(), seq, occurredAt);
        sequenceRepository.recordLastActivityForSeq(
                room.getId(),
                seq,
                ChatLastActivityService.createLastActivity(
                        saved.getId(),
                        "POST",
                        authorAccountId,
                        saved.getTitle(),
                        saved.getContent(),
                        saved.getSharedPostId() != null,
                        occurredAt));
        sequenceRepository.advanceMemberLastReadSeq(room.getId(), authorAccountId, seq);

        AccountSummary author = accountQueryService.findEnabledAccount(authorAccountId).orElse(null);
        publishPostCreatedEvent(room, saved, author, seq, attachedSummaries);
        publishPostCreatedNotifications(room, saved, authorAccountId, activeMembers, attachedSummaries);
    }

    private ChatChannelPostDocument persistPostWithOutbox(
            ChatChannelPostDocument post, ChatRoomDocument room, int attachmentCount) {
        if (chatOutboxService == null || !chatOutboxService.isEnabled()) {
            return postRepository.save(post);
        }
        return chatOutboxService.executeAtomically(() -> {
            ChatChannelPostDocument savedPost = postRepository.save(post);
            String routingKey = ChatMessagingConventions.routingKey("channel-post", "created");
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("postId", savedPost.getId().toString());
            payload.put("channelId", room.getId().toString());
            if (room.getProjectId() != null) {
                payload.put("projectId", room.getProjectId().toString());
            }
            payload.put("authorAccountId", savedPost.getAuthorAccountId().toString());
            payload.put("postCategory", savedPost.getPostCategory().name());
            payload.put("attachmentCount", attachmentCount);
            payload.put("mentionAll", savedPost.isMentionAll());
            payload.put("createdAt", savedPost.getCreatedAt().toString());

            EventEnvelope<Map<String, Object>> envelope = EventEnvelope.of(
                    routingKey, "channel-post", savedPost.getId().toString(), payload);
            chatOutboxService.enqueue(
                    ChatMessagingConventions.CHAT_EVENTS_EXCHANGE, routingKey, envelope, null);
            return savedPost;
        });
    }

    private ChatChannelPostPageResponse listPostsInternal(
            ChatRoomDocument room, UUID callerAccountId, String beforeCursor, Integer requestedSize) {
        int size = postValidator.validateAndResolvePageSize(requestedSize);
        PostCursor cursor = postValidator.decodeCursor(beforeCursor);
        PageRequest pageable = PageRequest.of(0, size);

        Slice<ChatChannelPostDocument> slice = cursor == null
                ? postRepository.findByChannelIdOrderByCreatedAtDescIdDesc(room.getId(), pageable)
                : postRepository.findPageByChannelIdBeforeCursor(
                        room.getId(), cursor.createdAt(), cursor.postId(), pageable);

        List<ChatChannelPostDocument> docs = slice.getContent();
        List<ChatChannelPostResponse> items = buildPostResponses(docs, callerAccountId);
        String nextCursor = null;
        if (slice.hasNext() && !docs.isEmpty()) {
            ChatChannelPostDocument last = docs.getLast();
            nextCursor = postValidator.encodeCursor(last.getCreatedAt(), last.getId());
        }
        return new ChatChannelPostPageResponse(items, nextCursor);
    }

    private ChatChannelPostResponse getPostInternal(
            AuthorizedChannelContext ctx, UUID postId, UUID callerAccountId) {
        ChatChannelPostDocument post = postRepository
                .findByIdAndChannelId(postId, ctx.room().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Channel post was not found"));
        if (!post.isPublished()) {
            boolean isAuthor = callerAccountId.equals(post.getAuthorAccountId());
            boolean isOwnerInspectingActionRequired =
                    post.effectivePublicationStatus() == ChatChannelPostStatus.ACTION_REQUIRED
                            && isChannelOwner(ctx);
            if (!isAuthor && !isOwnerInspectingActionRequired) {
                throw new ResourceNotFoundException("Channel post was not found");
            }
        }
        return buildPostResponse(post, callerAccountId);
    }

    private List<ChatChannelPostResponse> listDraftPostsInternal(
            AuthorizedChannelContext ctx, UUID callerAccountId, ChatChannelPostStatus statusFilter) {
        if (statusFilter != null && !UNPUBLISHED_STATUSES.contains(statusFilter)) {
            throw new AppException(
                    ErrorCode.VALIDATION_FAILED,
                    "status filter must be one of DRAFT, SCHEDULED, ACTION_REQUIRED, or PUBLISH_FAILED");
        }
        EnumSet<ChatChannelPostStatus> targetStatuses = statusFilter == null
                ? EnumSet.copyOf(UNPUBLISHED_STATUSES)
                : EnumSet.of(statusFilter);

        Map<UUID, ChatChannelPostDocument> merged = new LinkedHashMap<>();
        for (ChatChannelPostDocument doc :
                postRepository.findAuthorUnpublishedPosts(ctx.room().getId(), callerAccountId, targetStatuses)) {
            merged.put(doc.getId(), doc);
        }
        if (isChannelOwner(ctx) && targetStatuses.contains(ChatChannelPostStatus.ACTION_REQUIRED)) {
            for (ChatChannelPostDocument doc :
                    postRepository.findChannelActionRequiredPosts(ctx.room().getId())) {
                merged.putIfAbsent(doc.getId(), doc);
            }
        }
        return buildPostResponses(List.copyOf(merged.values()), callerAccountId);
    }

    private ChatChannelPostResponse schedulePostInternal(
            AuthorizedChannelContext ctx,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostScheduleRequest request) {
        rejectViewerWrite(ctx, "VIEWER cannot schedule posts in a channel");
        ChatChannelPostDocument post = postRepository
                .findByIdAndChannelId(postId, ctx.room().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Channel post was not found"));
        if (!callerAccountId.equals(post.getAuthorAccountId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the post author can schedule this post");
        }
        if (post.isDeleted()) {
            throw new BusinessConflictException(
                    ErrorCode.CHANNEL_POST_DELETED, "Deleted channel posts cannot be scheduled");
        }
        ChatChannelPostStatus currentStatus = post.effectivePublicationStatus();
        if (currentStatus != ChatChannelPostStatus.DRAFT
                && currentStatus != ChatChannelPostStatus.SCHEDULED
                && currentStatus != ChatChannelPostStatus.PUBLISH_FAILED) {
            throw new BusinessConflictException(
                    ErrorCode.CHANNEL_POST_INVALID_STATE,
                    "Only DRAFT, SCHEDULED, or PUBLISH_FAILED posts can be scheduled");
        }

        ValidatedSchedule schedule = validateScheduleInput(request.scheduledAt(), request.scheduleTimezone());
        post.setPublicationStatus(ChatChannelPostStatus.SCHEDULED);
        post.setScheduledAt(schedule.scheduledAt());
        post.setScheduleTimezone(schedule.timezone());
        post.setNextPublishAttemptAt(schedule.scheduledAt());
        post.setPublishLeaseExpiresAt(null);
        post.setPublishRetryCount(0);
        post.setPublishFailureReason(null);
        post.setEditedAt(Instant.now());
        return buildPostResponse(postRepository.save(post), callerAccountId);
    }

    private ChatChannelPostResponse cancelScheduleInternal(
            AuthorizedChannelContext ctx, UUID postId, UUID callerAccountId) {
        rejectViewerWrite(ctx, "VIEWER cannot cancel scheduled posts in a channel");
        ChatChannelPostDocument post = postRepository
                .findByIdAndChannelId(postId, ctx.room().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Channel post was not found"));
        if (!callerAccountId.equals(post.getAuthorAccountId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the post author can cancel this schedule");
        }
        if (post.isDeleted()) {
            throw new BusinessConflictException(
                    ErrorCode.CHANNEL_POST_DELETED, "Deleted channel posts cannot be updated");
        }
        if (post.effectivePublicationStatus() != ChatChannelPostStatus.SCHEDULED) {
            throw new BusinessConflictException(
                    ErrorCode.CHANNEL_POST_INVALID_STATE, "Only SCHEDULED posts can have their schedule canceled");
        }

        post.setPublicationStatus(ChatChannelPostStatus.DRAFT);
        post.setScheduledAt(null);
        post.setNextPublishAttemptAt(null);
        post.setPublishLeaseExpiresAt(null);
        post.setEditedAt(Instant.now());
        return buildPostResponse(postRepository.save(post), callerAccountId);
    }

    private ChatChannelPostResponse publishDraftInternal(
            AuthorizedChannelContext ctx, UUID postId, UUID callerAccountId) {
        rejectViewerWrite(ctx, "VIEWER cannot publish posts in a channel");
        ChatChannelPostDocument post = postRepository
                .findByIdAndChannelId(postId, ctx.room().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Channel post was not found"));
        if (!callerAccountId.equals(post.getAuthorAccountId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the post author can publish this draft");
        }
        if (post.isDeleted()) {
            throw new BusinessConflictException(
                    ErrorCode.CHANNEL_POST_DELETED, "Deleted channel posts cannot be published");
        }
        ChatChannelPostStatus currentStatus = post.effectivePublicationStatus();
        if (currentStatus != ChatChannelPostStatus.DRAFT
                && currentStatus != ChatChannelPostStatus.SCHEDULED
                && currentStatus != ChatChannelPostStatus.PUBLISH_FAILED) {
            throw new BusinessConflictException(
                    ErrorCode.CHANNEL_POST_INVALID_STATE,
                    "Post is not in a publishable draft or scheduled state");
        }

        Instant leaseUntil = Instant.now().plusSeconds(MANUAL_PUBLISH_LEASE_SECONDS);
        ChatChannelPostDocument claimed = postRepository
                .claimPostForManualPublish(ctx.room().getId(), postId, callerAccountId, leaseUntil)
                .orElseThrow(() -> new BusinessConflictException(
                        ErrorCode.CHANNEL_POST_INVALID_STATE,
                        "Post is already being published or has already been published"));

        ChatChannelPostDocument published = completeScheduledPublication(ctx.room(), claimed);
        return buildPostResponse(published, callerAccountId);
    }

    private ChatChannelPostResponse updatePostInternal(
            AuthorizedChannelContext ctx, UUID postId, UUID callerAccountId, ChatChannelPostUpdateRequest request) {
        rejectViewerWrite(ctx, "VIEWER cannot edit posts in a channel");

        ChatChannelPostDocument post = postRepository
                .findByIdAndChannelId(postId, ctx.room().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Channel post was not found"));
        if (!callerAccountId.equals(post.getAuthorAccountId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the post author can edit this post");
        }
        if (post.isDeleted()) {
            throw new BusinessConflictException(
                    ErrorCode.CHANNEL_POST_DELETED, "Deleted channel posts cannot be edited");
        }
        ChatChannelPostStatus currentStatus = post.effectivePublicationStatus();
        if (currentStatus == ChatChannelPostStatus.PUBLISHING
                || currentStatus == ChatChannelPostStatus.ACTION_REQUIRED) {
            throw new BusinessConflictException(
                    ErrorCode.CHANNEL_POST_INVALID_STATE,
                    "Post in state " + currentStatus + " cannot be edited");
        }

        boolean hasExistingMediaOrShare =
                (post.getAttachmentIds() != null && !post.getAttachmentIds().isEmpty())
                        || post.getSharedPostId() != null;
        ValidatedPostFields fields = postValidator.validatePostFields(request.title(), request.postCategory());
        ResolvedPostContent resolvedContent =
                resolvePostContent(request.content(), request.contentHtml(), hasExistingMediaOrShare);
        String normalizedContent = resolvedContent.plainText();

        boolean previousMentionAll = post.isMentionAll();
        Set<UUID> previousMentioned = post.getMentionedAccountIds() == null
                ? Set.of()
                : Set.copyOf(post.getMentionedAccountIds());

        List<ChatRoomMemberDocument> activeMembers =
                memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(ctx.room().getId(), ChatMemberStatus.ACTIVE);
        List<UUID> normalizedMentions = normalizeMentionedAccountIds(
                callerAccountId, request.mentionedAccountIds(), activeMembers);

        Instant now = Instant.now();
        post.setTitle(fields.normalizedTitle());
        post.setPostCategory(fields.category());
        post.setContent(normalizedContent);
        post.setContentHtml(resolvedContent.cleanHtml());
        post.setMentionedAccountIds(normalizedMentions);
        post.setMentionAll(request.isMentionAllEnabled());
        post.setEditedAt(now);

        if (!post.isPublished()) {
            if (request.scheduledAt() != null) {
                ValidatedSchedule schedule =
                        validateScheduleInput(request.scheduledAt(), request.scheduleTimezone());
                post.setPublicationStatus(ChatChannelPostStatus.SCHEDULED);
                post.setScheduledAt(schedule.scheduledAt());
                post.setScheduleTimezone(schedule.timezone());
                post.setNextPublishAttemptAt(schedule.scheduledAt());
                post.setPublishRetryCount(0);
                post.setPublishFailureReason(null);
            } else if (StringUtils.hasText(request.scheduleTimezone())) {
                post.setScheduleTimezone(validateScheduleTimezone(request.scheduleTimezone()));
            }
            return buildPostResponse(postRepository.save(post), callerAccountId);
        }

        ChatChannelPostDocument saved = postRepository.save(post);
        lastActivityService.updateLastActivityIfMatchesSource(
                ctx.room().getId(),
                saved.getId(),
                "POST",
                saved.getTitle(),
                normalizedContent,
                saved.getSharedPostId() != null);
        touchRoomUpdatedAt(ctx.room(), now);

        Map<String, Object> eventData = new LinkedHashMap<>();
        eventData.put("postId", saved.getId());
        eventData.put("title", saved.getTitle());
        eventData.put("postCategory", saved.getPostCategory().name());
        eventData.put("content", saved.getContent());
        eventData.put("contentHtml", saved.getContentHtml());
        eventData.put(
                "mentionedAccountIds",
                saved.getMentionedAccountIds() != null ? saved.getMentionedAccountIds() : List.of());
        eventData.put("mentionAll", saved.isMentionAll());
        eventData.put("editedAt", saved.getEditedAt());
        publishRoomEventSafe(ctx.room(), ChatEventType.POST_UPDATED, eventData);

        publishPostUpdateMentionNotifications(
                ctx.room(), saved, callerAccountId, activeMembers, previousMentionAll, previousMentioned);

        return buildPostResponse(saved, callerAccountId);
    }

    private ChatChannelPostResponse deletePostInternal(
            AuthorizedChannelContext ctx, UUID postId, UUID callerAccountId) {
        rejectViewerWrite(ctx, "VIEWER cannot delete posts in a channel");

        ChatChannelPostDocument post = postRepository
                .findByIdAndChannelId(postId, ctx.room().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Channel post was not found"));

        boolean isAuthor = callerAccountId.equals(post.getAuthorAccountId());
        if (!post.isPublished()) {
            // AC-02 / Open Product Decisions: only the author may delete unpublished/action-required posts.
            if (!isAuthor) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "Only the post author can delete this unpublished post");
            }
            if (post.effectivePublicationStatus() == ChatChannelPostStatus.PUBLISHING) {
                throw new BusinessConflictException(
                        ErrorCode.CHANNEL_POST_INVALID_STATE, "Post is currently publishing and cannot be deleted");
            }
            if (post.isDeleted()) {
                return buildPostResponse(post, callerAccountId);
            }
            Instant now = Instant.now();
            post.setDeletedAt(now);
            post.setDeletedBy(callerAccountId);
            post.setNextPublishAttemptAt(null);
            post.setPublishLeaseExpiresAt(null);
            ChatChannelPostDocument saved = postRepository.save(post);
            if (post.getAttachmentIds() != null && !post.getAttachmentIds().isEmpty() && attachmentService != null) {
                attachmentService.markDeletedByTarget(ChatAttachmentTargetType.CHANNEL_POST, saved.getId());
            }
            return buildPostResponse(saved, callerAccountId);
        }

        boolean isModerator = isChannelOwner(ctx);
        if (!isAuthor && !isModerator) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Only the author or channel moderator can delete this post");
        }

        if (post.isDeleted()) {
            return buildPostResponse(post, callerAccountId);
        }

        boolean wasPinned = post.isPinned();
        Instant now = Instant.now();
        post.setDeletedAt(now);
        post.setDeletedBy(callerAccountId);
        post.setPinnedAt(null);
        post.setPinnedBy(null);
        ChatChannelPostDocument saved = postRepository.save(post);
        if (post.getAttachmentIds() != null && !post.getAttachmentIds().isEmpty() && attachmentService != null) {
            attachmentService.markDeletedByTarget(ChatAttachmentTargetType.CHANNEL_POST, saved.getId());
        }
        lastActivityService.updateLastActivityIfMatchesSource(
                ctx.room().getId(), saved.getId(), "DELETED", null, null, false);
        touchRoomUpdatedAt(ctx.room(), now);

        Map<String, Object> eventData = new LinkedHashMap<>();
        eventData.put("postId", saved.getId());
        eventData.put("deleted", true);
        eventData.put("deletedBy", saved.getDeletedBy());
        eventData.put("deletedAt", saved.getDeletedAt());
        publishRoomEventSafe(ctx.room(), ChatEventType.POST_DELETED, eventData);
        if (wasPinned) {
            publishPinChangedEvent(ctx.room(), ChatEventType.POST_UNPINNED, saved.getId(), null, null);
        }

        return buildPostResponse(saved, callerAccountId);
    }

    private ChatChannelPostReactionResponse upsertReactionInternal(
            AuthorizedChannelContext ctx,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostReactionRequest request) {
        rejectViewerWrite(ctx, "VIEWER cannot react to channel posts");

        ChatChannelPostDocument post = requirePublishedPost(
                ctx.room().getId(), postId, "Cannot react to a deleted channel post");

        Instant now = Instant.now();
        Optional<ChatChannelPostReactionDocument> existingOpt =
                reactionRepository.findByPostIdAndAccountId(postId, callerAccountId);
        boolean changed = true;
        if (existingOpt.isPresent()) {
            ChatChannelPostReactionDocument existing = existingOpt.get();
            if (existing.getReactionType() == request.reactionType()) {
                changed = false;
            } else {
                existing.setReactionType(request.reactionType());
                existing.setUpdatedAt(now);
                reactionRepository.save(existing);
            }
        } else {
            ChatChannelPostReactionDocument reaction = new ChatChannelPostReactionDocument();
            reaction.setId(UUID.randomUUID());
            reaction.setPostId(postId);
            reaction.setChannelId(ctx.room().getId());
            reaction.setProjectId(ctx.room().getProjectId());
            reaction.setAccountId(callerAccountId);
            reaction.setReactionType(request.reactionType());
            reaction.setCreatedAt(now);
            reaction.setUpdatedAt(now);
            try {
                reactionRepository.save(reaction);
            } catch (DuplicateKeyException ex) {
                ChatChannelPostReactionDocument retryExisting = reactionRepository
                        .findByPostIdAndAccountId(postId, callerAccountId)
                        .orElseThrow(() -> ex);
                retryExisting.setReactionType(request.reactionType());
                retryExisting.setUpdatedAt(now);
                reactionRepository.save(retryExisting);
            }
        }

        Map<ChatPostReactionType, Long> counts = countReactionsForPost(postId);
        if (changed) {
            publishReactionChangedEvent(ctx.room(), postId, callerAccountId, request.reactionType(), counts);
        }
        return new ChatChannelPostReactionResponse(postId, counts, request.reactionType());
    }

    private void removeReactionInternal(AuthorizedChannelContext ctx, UUID postId, UUID callerAccountId) {
        rejectViewerWrite(ctx, "VIEWER cannot remove reactions in a channel");

        ChatChannelPostDocument post = requirePublishedPost(
                ctx.room().getId(), postId, "Cannot react to a deleted channel post");

        long deleted = reactionRepository.deleteByPostIdAndAccountId(postId, callerAccountId);
        if (deleted > 0) {
            Map<ChatPostReactionType, Long> counts = countReactionsForPost(postId);
            publishReactionChangedEvent(ctx.room(), postId, callerAccountId, null, counts);
        }
    }

    private PostShareResult sharePostInternal(
            AuthorizedChannelContext ctx, UUID postId, UUID callerAccountId, ChatChannelPostShareRequest request) {
        rejectViewerWrite(ctx, "VIEWER cannot share channel posts");

        ChatRoomDocument sourceRoom = ctx.room();
        ChatChannelPostDocument sourcePost = requirePublishedPost(
                sourceRoom.getId(), postId, "Deleted channel posts cannot be shared");
        if (request.targetRoomId().equals(sourceRoom.getId())) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Cannot share a post into the same channel");
        }

        String normalizedComment = postValidator.validateAndNormalizeOptionalComment(request.comment());
        ChatRoomDocument targetRoom = validateShareTargetRoom(sourceRoom, request.targetRoomId(), callerAccountId);

        if (targetRoom.getRoomType() == ChatRoomType.CHANNEL) {
            return shareToChannelTarget(targetRoom, sourcePost.getId(), request.clientShareId(), normalizedComment, callerAccountId);
        }
        return shareToMessageRoomTarget(targetRoom, sourcePost.getId(), request.clientShareId(), normalizedComment, callerAccountId);
    }

    private ChatRoomDocument validateShareTargetRoom(
            ChatRoomDocument sourceRoom, UUID targetRoomId, UUID callerAccountId) {
        ChatRoomDocument targetRoom = roomRepository
                .findById(targetRoomId)
                .orElseThrow(() -> new ResourceNotFoundException("Target room was not found"));
        memberRepository
                .findByRoomIdAndAccountIdAndStatus(targetRoomId, callerAccountId, ChatMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("Target room was not found or access denied"));

        // Posts from a project channel may only be shared to channels or groups within the same project.
        if (sourceRoom.getProjectId() != null) {
            boolean sameProject = sourceRoom.getProjectId().equals(targetRoom.getProjectId());
            boolean allowedRoomType =
                    targetRoom.getRoomType() == ChatRoomType.CHANNEL || targetRoom.getRoomType() == ChatRoomType.GROUP;
            if (!sameProject || !allowedRoomType) {
                throw new AppException(
                        ErrorCode.VALIDATION_FAILED,
                        "Project channel posts can only be shared to channels or groups within the same project");
            }
        }

        ProjectRole targetProjectRole = null;
        if (targetRoom.getProjectId() != null) {
            ProjectAccessSnapshot targetProject = projectAccessService
                    .findProjectAccessSnapshot(targetRoom.getProjectId(), callerAccountId)
                    .orElseThrow(() -> new ResourceNotFoundException("Target room was not found or access denied"));
            if (targetProject.projectArchived()) {
                throw new BusinessConflictException(ErrorCode.PROJECT_ARCHIVED, "Archived projects are read-only");
            }
            targetProjectRole = targetProject.role();
        }

        if (targetRoom.getRoomType() == ChatRoomType.CHANNEL) {
            if (targetProjectRole == ProjectRole.VIEWER) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "VIEWER cannot share posts into this channel");
            }
            if (targetRoom.isArchived()) {
                throw new BusinessConflictException(ErrorCode.CHANNEL_ARCHIVED, "Archived channels are read-only");
            }
        } else if (targetRoom.getRoomType() == ChatRoomType.GROUP) {
            if (targetRoom.getStatus() == ChatRoomStatus.PENDING_ACTIVATION
                    || targetRoom.getStatus() == ChatRoomStatus.SUSPENDED_MIN_MEMBERS) {
                throw new BusinessConflictException(
                        ErrorCode.RESOURCE_CONFLICT, "Target group is not active due to minimum member requirement");
            }
            if (targetRoom.isArchived()) {
                throw new BusinessConflictException(ErrorCode.GROUP_ARCHIVED, "Archived groups are read-only");
            }
        }
        return targetRoom;
    }

    private PostShareResult shareToChannelTarget(
            ChatRoomDocument targetChannel,
            UUID sharedPostId,
            UUID clientShareId,
            String normalizedComment,
            UUID callerAccountId) {
        Optional<ChatChannelPostDocument> existingOpt =
                postRepository.findByChannelIdAndClientPostId(targetChannel.getId(), clientShareId);
        if (existingOpt.isPresent()) {
            return new PostShareResult(
                    new ChatChannelPostShareResponse(
                            targetChannel.getId(), "CHANNEL", existingOpt.get().getId(), null),
                    false);
        }

        Instant now = Instant.now();
        ChatChannelPostDocument sharedPost = new ChatChannelPostDocument();
        sharedPost.setId(UUID.randomUUID());
        sharedPost.setChannelId(targetChannel.getId());
        sharedPost.setProjectId(targetChannel.getProjectId());
        sharedPost.setAuthorAccountId(callerAccountId);
        sharedPost.setClientPostId(clientShareId);
        sharedPost.setPostCategory(ChatPostCategory.GENERAL);
        sharedPost.setContent(normalizedComment);
        sharedPost.setSharedPostId(sharedPostId);
        sharedPost.setCreatedAt(now);

        ChatChannelPostDocument saved;
        try {
            saved = postRepository.save(sharedPost);
        } catch (DuplicateKeyException ex) {
            ChatChannelPostDocument retryExisting = postRepository
                    .findByChannelIdAndClientPostId(targetChannel.getId(), clientShareId)
                    .orElseThrow(() -> ex);
            return new PostShareResult(
                    new ChatChannelPostShareResponse(targetChannel.getId(), "CHANNEL", retryExisting.getId(), null),
                    false);
        }

        long seq = sequenceRepository.nextSequence(targetChannel.getId());
        sequenceRepository.advanceRoomLastSeq(targetChannel.getId(), seq, now);
        sequenceRepository.recordLastActivityForSeq(
                targetChannel.getId(),
                seq,
                ChatLastActivityService.createLastActivity(
                        saved.getId(), "POST", callerAccountId, null, normalizedComment, true, now));
        sequenceRepository.advanceMemberLastReadSeq(targetChannel.getId(), callerAccountId, seq);

        AccountSummary author = accountQueryService.findEnabledAccount(callerAccountId).orElse(null);
        publishPostCreatedEvent(targetChannel, saved, author, seq, List.of());
        return new PostShareResult(
                new ChatChannelPostShareResponse(targetChannel.getId(), "CHANNEL", saved.getId(), null), true);
    }

    private PostShareResult shareToMessageRoomTarget(
            ChatRoomDocument targetRoom,
            UUID sharedPostId,
            UUID clientShareId,
            String normalizedComment,
            UUID callerAccountId) {
        Optional<ChatMessageDocument> existingOpt =
                messageRepository.findByRoomIdAndClientMessageId(targetRoom.getId(), clientShareId);
        if (existingOpt.isPresent()) {
            return new PostShareResult(
                    new ChatChannelPostShareResponse(
                            targetRoom.getId(), targetRoom.getRoomType().name(), null, existingOpt.get().getId()),
                    false);
        }

        long seq = sequenceRepository.nextSequence(targetRoom.getId());
        Instant now = Instant.now();
        ChatMessageDocument message = new ChatMessageDocument();
        message.setId(UUID.randomUUID());
        message.setRoomId(targetRoom.getId());
        message.setProjectId(targetRoom.getProjectId());
        message.setSenderAccountId(callerAccountId);
        message.setSeq(seq);
        message.setClientMessageId(clientShareId);
        message.setContent(normalizedComment);
        message.setSharedPostId(sharedPostId);
        message.setCreatedAt(now);

        ChatMessageDocument saved;
        try {
            saved = messageRepository.save(message);
        } catch (DuplicateKeyException ex) {
            ChatMessageDocument retryExisting = messageRepository
                    .findByRoomIdAndClientMessageId(targetRoom.getId(), clientShareId)
                    .orElseThrow(() -> ex);
            return new PostShareResult(
                    new ChatChannelPostShareResponse(
                            targetRoom.getId(), targetRoom.getRoomType().name(), null, retryExisting.getId()),
                    false);
        }

        sequenceRepository.advanceRoomLastSeq(targetRoom.getId(), seq, now);
        sequenceRepository.recordLastActivityForSeq(
                targetRoom.getId(),
                seq,
                ChatLastActivityService.createLastActivity(
                        saved.getId(), "MESSAGE", callerAccountId, null, normalizedComment, true, now));
        sequenceRepository.advanceMemberLastReadSeq(targetRoom.getId(), callerAccountId, seq);

        AccountSummary sender = accountQueryService.findEnabledAccount(callerAccountId).orElse(null);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("messageId", saved.getId());
        data.put("seq", saved.getSeq());
        data.put("senderAccountId", saved.getSenderAccountId());
        data.put("senderDisplayName", sender != null ? sender.displayName() : null);
        data.put("senderAvatarUrl", sender != null ? sender.avatarUrl() : null);
        data.put("content", saved.getContent());
        data.put("sharedPostId", saved.getSharedPostId());
        data.put("clientMessageId", saved.getClientMessageId());
        data.put("createdAt", saved.getCreatedAt());
        publishRoomEventSafe(targetRoom, ChatEventType.MESSAGE_CREATED, data);

        return new PostShareResult(
                new ChatChannelPostShareResponse(
                        targetRoom.getId(), targetRoom.getRoomType().name(), null, saved.getId()),
                true);
    }

    private ChatChannelPostResponse buildPostResponse(ChatChannelPostDocument post, UUID viewerAccountId) {
        return buildPostResponses(List.of(post), viewerAccountId).getFirst();
    }

    private List<ChatChannelPostResponse> buildPostResponses(
            List<ChatChannelPostDocument> posts, UUID viewerAccountId) {
        if (posts.isEmpty()) {
            return List.of();
        }

        Set<UUID> authorIds = new HashSet<>();
        Set<UUID> nonDeletedPostIds = new HashSet<>();
        Set<UUID> sharedPostIds = new HashSet<>();
        for (ChatChannelPostDocument post : posts) {
            if (post.getAuthorAccountId() != null) {
                authorIds.add(post.getAuthorAccountId());
            }
            if (!post.isDeleted()) {
                nonDeletedPostIds.add(post.getId());
                if (post.getSharedPostId() != null) {
                    sharedPostIds.add(post.getSharedPostId());
                }
            }
        }

        Map<UUID, AccountSummary> authors =
                authorIds.isEmpty() ? Map.of() : accountQueryService.findAccountSummariesByIds(authorIds);

        Map<UUID, Map<ChatPostReactionType, Long>> countsByPost = new HashMap<>();
        Map<UUID, ChatPostReactionType> myReactionsByPost = new HashMap<>();
        Map<UUID, Long> commentCountsByPost = new HashMap<>();
        if (!nonDeletedPostIds.isEmpty()) {
            for (ChatChannelPostReactionDocument reaction : reactionRepository.findByPostIdIn(nonDeletedPostIds)) {
                countsByPost
                        .computeIfAbsent(reaction.getPostId(), ignored -> new EnumMap<>(ChatPostReactionType.class))
                        .merge(reaction.getReactionType(), 1L, Long::sum);
                if (viewerAccountId.equals(reaction.getAccountId())) {
                    myReactionsByPost.put(reaction.getPostId(), reaction.getReactionType());
                }
            }
            for (ChatChannelPostCommentDocument comment :
                    commentRepository.findByPostIdInAndDeletedAtIsNull(nonDeletedPostIds)) {
                commentCountsByPost.merge(comment.getPostId(), 1L, Long::sum);
            }
        }

        Map<UUID, ChatSharedPostPreviewResponse> previews = sharedPostIds.isEmpty()
                ? Map.of()
                : previewQuery.resolvePreviews(sharedPostIds, viewerAccountId);

        Map<UUID, List<ChatAttachmentSummaryResponse>> attachmentsByPost =
                (!nonDeletedPostIds.isEmpty() && attachmentService != null)
                        ? attachmentService.findSummariesByTargets(
                                ChatAttachmentTargetType.CHANNEL_POST, nonDeletedPostIds)
                        : Map.of();

        List<ChatChannelPostResponse> responses = new ArrayList<>(posts.size());
        for (ChatChannelPostDocument post : posts) {
            AccountSummary author = authors.get(post.getAuthorAccountId());
            boolean deleted = post.isDeleted();
            List<ChatAttachmentSummaryResponse> postAttachments =
                    deleted ? List.of() : attachmentsByPost.getOrDefault(post.getId(), List.of());
            List<UUID> mentions = (!deleted && post.getMentionedAccountIds() != null)
                    ? post.getMentionedAccountIds()
                    : List.of();
            responses.add(new ChatChannelPostResponse(
                    post.getId(),
                    post.getChannelId(),
                    post.getProjectId(),
                    post.getAuthorAccountId(),
                    author != null ? author.displayName() : null,
                    author != null ? author.avatarUrl() : null,
                    post.getClientPostId(),
                    deleted ? null : post.getTitle(),
                    deleted ? null : post.getPostCategory(),
                    deleted ? null : post.getContent(),
                    deleted || post.getSharedPostId() == null ? null : previews.get(post.getSharedPostId()),
                    deleted ? Map.of() : countsByPost.getOrDefault(post.getId(), Map.of()),
                    deleted ? null : myReactionsByPost.get(post.getId()),
                    deleted ? 0L : commentCountsByPost.getOrDefault(post.getId(), 0L),
                    deleted,
                    post.getEditedAt(),
                    post.getDeletedAt(),
                    post.getDeletedBy(),
                    post.getCreatedAt(),
                    postAttachments,
                    mentions,
                    !deleted && post.isMentionAll(),
                    deleted ? null : post.getPinnedAt(),
                    deleted ? null : post.getPinnedBy(),
                    deleted ? null : post.getContentHtml(),
                    post.effectivePublicationStatus(),
                    post.getScheduledAt(),
                    post.getScheduleTimezone(),
                    post.getPublishedAt(),
                    post.getPublishFailureReason()));
        }
        return responses;
    }

    private List<ChatChannelPostResponse> searchPostsInternal(
            ChatRoomDocument room, UUID callerAccountId, String rawQuery, Integer requestedLimit) {
        String normalizedQuery = postValidator.validateAndNormalizeSearchQuery(rawQuery);
        int safeLimit = postValidator.validateAndResolveSearchLimit(requestedLimit);
        List<ChatChannelPostDocument> matched = postRepository.searchActivePosts(
                room.getId(), Pattern.quote(normalizedQuery), PageRequest.of(0, safeLimit));
        return buildPostResponses(matched, callerAccountId);
    }

    private List<ChatChannelPostResponse> listPinnedPostsInternal(ChatRoomDocument room, UUID callerAccountId) {
        List<ChatChannelPostDocument> pinned =
                postRepository.findByChannelIdAndPinnedAtIsNotNullAndDeletedAtIsNullOrderByPinnedAtDesc(
                        room.getId());
        return buildPostResponses(pinned, callerAccountId);
    }

    private ChatChannelPostResponse pinPostInternal(
            AuthorizedChannelContext ctx, UUID postId, UUID callerAccountId) {
        ChatRoomDocument room = ctx.room();
        ChatChannelPostDocument post = requirePublishedPost(
                room.getId(), postId, "Deleted channel posts cannot be pinned");
        if (post.isPinned()) {
            return buildPostResponse(post, callerAccountId);
        }
        long currentPinnedCount =
                postRepository.countByChannelIdAndPinnedAtIsNotNullAndDeletedAtIsNull(room.getId());
        if (currentPinnedCount >= MAX_PINNED_POSTS_PER_CHANNEL) {
            throw new BusinessConflictException(
                    ErrorCode.PIN_LIMIT_REACHED,
                    "Channel already has the maximum of " + MAX_PINNED_POSTS_PER_CHANNEL + " pinned posts");
        }
        Instant now = Instant.now();
        post.setPinnedAt(now);
        post.setPinnedBy(callerAccountId);
        ChatChannelPostDocument saved = postRepository.save(post);
        publishPinChangedEvent(room, ChatEventType.POST_PINNED, saved.getId(), now, callerAccountId);
        return buildPostResponse(saved, callerAccountId);
    }

    private ChatChannelPostResponse unpinPostInternal(
            AuthorizedChannelContext ctx, UUID postId, UUID callerAccountId) {
        ChatRoomDocument room = ctx.room();
        ChatChannelPostDocument post = requirePublishedPost(
                room.getId(), postId, "Deleted channel posts cannot be unpinned");
        if (!post.isPinned()) {
            return buildPostResponse(post, callerAccountId);
        }
        post.setPinnedAt(null);
        post.setPinnedBy(null);
        ChatChannelPostDocument saved = postRepository.save(post);
        publishPinChangedEvent(room, ChatEventType.POST_UNPINNED, saved.getId(), null, null);
        return buildPostResponse(saved, callerAccountId);
    }

    private Map<ChatPostReactionType, Long> countReactionsForPost(UUID postId) {
        Map<ChatPostReactionType, Long> counts = new EnumMap<>(ChatPostReactionType.class);
        for (ChatChannelPostReactionDocument reaction : reactionRepository.findByPostId(postId)) {
            counts.merge(reaction.getReactionType(), 1L, Long::sum);
        }
        return counts;
    }

    private void touchRoomUpdatedAt(ChatRoomDocument room, Instant now) {
        // Atomic $max keeps lastSeq >= 0 and avoids overwriting concurrent lastSeq/lastActivity updates.
        sequenceRepository.advanceRoomLastSeq(room.getId(), 0L, now);
    }

    private void publishPostCreatedEvent(
            ChatRoomDocument room,
            ChatChannelPostDocument post,
            AccountSummary author,
            long seq,
            List<ChatAttachmentSummaryResponse> attachments) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("postId", post.getId());
        data.put("channelId", post.getChannelId());
        if (seq > 0) {
            data.put("seq", seq);
        }
        data.put("authorAccountId", post.getAuthorAccountId());
        data.put("authorDisplayName", author != null ? author.displayName() : null);
        data.put("authorAvatarUrl", author != null ? author.avatarUrl() : null);
        data.put("title", post.getTitle());
        data.put("postCategory", post.getPostCategory() != null ? post.getPostCategory().name() : null);
        data.put("content", post.getContent());
        data.put("contentHtml", post.getContentHtml());
        data.put("sharedPostId", post.getSharedPostId());
        data.put("attachments", attachments != null ? attachments : List.of());
        data.put(
                "mentionedAccountIds",
                post.getMentionedAccountIds() != null ? post.getMentionedAccountIds() : List.of());
        data.put("mentionAll", post.isMentionAll());
        data.put("pinnedAt", post.getPinnedAt());
        data.put("pinnedBy", post.getPinnedBy());
        data.put("clientPostId", post.getClientPostId());
        data.put("createdAt", post.getCreatedAt());
        publishRoomEventSafe(room, ChatEventType.POST_CREATED, data);
    }

    private ResolvedPostContent resolvePostContent(
            String rawContent, String rawContentHtml, boolean allowEmpty) {
        if (rawContentHtml != null && !rawContentHtml.isBlank()) {
            SanitizedRichText sanitized = htmlSanitizer.sanitize(rawContentHtml);
            if (!sanitized.hasContent()) {
                if (allowEmpty) {
                    return new ResolvedPostContent(null, null);
                }
                throw new AppException(ErrorCode.VALIDATION_FAILED, "Post content must not be blank");
            }
            String normalizedPlain = postValidator.validateAndNormalizeContent(sanitized.plainText());
            return new ResolvedPostContent(normalizedPlain, sanitized.cleanHtml());
        }
        String normalizedPlain = allowEmpty
                ? postValidator.validateAndNormalizeOptionalContent(rawContent)
                : postValidator.validateAndNormalizeContent(rawContent);
        return new ResolvedPostContent(normalizedPlain, null);
    }

    private record ResolvedPostContent(String plainText, String cleanHtml) {
    }

    private void publishPinChangedEvent(
            ChatRoomDocument room, ChatEventType eventType, UUID postId, Instant pinnedAt, UUID pinnedBy) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("postId", postId);
        data.put("channelId", room.getId());
        data.put("pinnedAt", pinnedAt);
        data.put("pinnedBy", pinnedBy);
        publishRoomEventSafe(room, eventType, data);
    }

    private void publishPostCreatedNotifications(
            ChatRoomDocument room,
            ChatChannelPostDocument saved,
            UUID actorAccountId,
            List<ChatRoomMemberDocument> activeMembers,
            List<ChatAttachmentSummaryResponse> attachments) {
        if (applicationEventPublisher == null || activeMembers == null || activeMembers.isEmpty()) {
            return;
        }
        String previewText = buildNotificationPreviewText(saved, attachments);
        Set<UUID> explicitMentions = saved.getMentionedAccountIds() == null
                ? Set.of()
                : Set.copyOf(saved.getMentionedAccountIds());

        Set<UUID> mentionRecipients = activeMembers.stream()
                .filter(m -> !m.isMuted())
                .map(ChatRoomMemberDocument::getAccountId)
                .filter(Objects::nonNull)
                .filter(id -> !Objects.equals(id, actorAccountId))
                .filter(id -> saved.isMentionAll() || explicitMentions.contains(id))
                .collect(Collectors.toSet());

        if (!mentionRecipients.isEmpty()) {
            applicationEventPublisher.publishEvent(new ChatNotificationRequestedEvent(
                    "CHAT_MENTION",
                    room.getProjectId(),
                    actorAccountId,
                    "CHANNEL_POST",
                    saved.getId(),
                    room.getId(),
                    "CHANNEL",
                    room.getName(),
                    previewText,
                    mentionRecipients,
                    Instant.now()));
        }

        if (saved.getPostCategory() == ChatPostCategory.ANNOUNCEMENT) {
            Set<UUID> announcementRecipients = activeMembers.stream()
                    .filter(m -> !m.isMuted())
                    .map(ChatRoomMemberDocument::getAccountId)
                    .filter(Objects::nonNull)
                    .filter(id -> !Objects.equals(id, actorAccountId))
                    .filter(id -> !mentionRecipients.contains(id))
                    .collect(Collectors.toSet());
            if (!announcementRecipients.isEmpty()) {
                applicationEventPublisher.publishEvent(new ChatNotificationRequestedEvent(
                        "CHAT_CHANNEL_ANNOUNCEMENT",
                        room.getProjectId(),
                        actorAccountId,
                        "CHANNEL_POST",
                        saved.getId(),
                        room.getId(),
                        "CHANNEL",
                        room.getName(),
                        previewText,
                        announcementRecipients,
                        Instant.now()));
            }
        }
    }

    private void publishPostUpdateMentionNotifications(
            ChatRoomDocument room,
            ChatChannelPostDocument saved,
            UUID actorAccountId,
            List<ChatRoomMemberDocument> activeMembers,
            boolean previousMentionAll,
            Set<UUID> previousMentioned) {
        if (applicationEventPublisher == null || activeMembers == null || activeMembers.isEmpty()) {
            return;
        }
        if (previousMentionAll) {
            return;
        }
        Set<UUID> currentMentioned = saved.getMentionedAccountIds() == null
                ? Set.of()
                : Set.copyOf(saved.getMentionedAccountIds());
        Set<UUID> newlyMentionedRecipients = activeMembers.stream()
                .filter(m -> !m.isMuted())
                .map(ChatRoomMemberDocument::getAccountId)
                .filter(Objects::nonNull)
                .filter(id -> !Objects.equals(id, actorAccountId))
                .filter(id -> !previousMentioned.contains(id))
                .filter(id -> saved.isMentionAll() || currentMentioned.contains(id))
                .collect(Collectors.toSet());
        if (!newlyMentionedRecipients.isEmpty()) {
            applicationEventPublisher.publishEvent(new ChatNotificationRequestedEvent(
                    "CHAT_MENTION",
                    room.getProjectId(),
                    actorAccountId,
                    "CHANNEL_POST",
                    saved.getId(),
                    room.getId(),
                    "CHANNEL",
                    room.getName(),
                    buildNotificationPreviewText(saved, List.of()),
                    newlyMentionedRecipients,
                    Instant.now()));
        }
    }

    private static List<UUID> normalizeMentionedAccountIds(
            UUID actorAccountId, List<UUID> rawIds, List<ChatRoomMemberDocument> activeMembers) {
        if (rawIds == null || rawIds.isEmpty() || activeMembers == null || activeMembers.isEmpty()) {
            return List.of();
        }
        Set<UUID> activeAccountIds = activeMembers.stream()
                .map(ChatRoomMemberDocument::getAccountId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<UUID> deduped = new LinkedHashSet<>();
        for (UUID candidate : rawIds) {
            if (candidate != null
                    && !Objects.equals(candidate, actorAccountId)
                    && activeAccountIds.contains(candidate)) {
                deduped.add(candidate);
            }
        }
        return List.copyOf(deduped);
    }

    private static String buildNotificationPreviewText(
            ChatChannelPostDocument post, List<ChatAttachmentSummaryResponse> attachments) {
        String preview = ChatLastActivityService.summarizePreview(post.getTitle(), post.getContent());
        if (!StringUtils.hasText(preview) && attachments != null && !attachments.isEmpty()) {
            preview = attachments.getFirst().originalFilename();
        }
        if (!StringUtils.hasText(preview)) {
            return null;
        }
        if (preview.length() <= MAX_NOTIFICATION_PREVIEW_CHARS) {
            return preview;
        }
        return preview.substring(0, MAX_NOTIFICATION_PREVIEW_CHARS - 3) + "...";
    }

    private void publishReactionChangedEvent(
            ChatRoomDocument room,
            UUID postId,
            UUID callerAccountId,
            ChatPostReactionType reactionType,
            Map<ChatPostReactionType, Long> counts) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("postId", postId);
        data.put("accountId", callerAccountId);
        data.put("reactionType", reactionType != null ? reactionType.name() : null);
        data.put("reactionCounts", counts);
        publishRoomEventSafe(room, ChatEventType.POST_REACTION_CHANGED, data);
    }

    private void publishRoomEventSafe(ChatRoomDocument room, ChatEventType eventType, Object data) {
        try {
            realtimePublisher.publishToRoom(
                    room.getId(),
                    room.getProjectId(),
                    new ChatEventPayload(eventType, room.getId(), room.getProjectId(), Instant.now(), data));
        } catch (RuntimeException ex) {
            log.warn("Failed to publish {} WebSocket event for room {}", eventType, room.getId(), ex);
            chatMetrics.incrementWsBroadcastError(eventType.name());
        }
    }

    private List<ChatChannelPostCommentResponse> listCommentsInternal(
            ChatRoomDocument room, UUID postId, UUID viewerAccountId) {
        ChatChannelPostDocument post = postRepository
                .findByIdAndChannelId(postId, room.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Channel post was not found"));
        if (!post.isPublished()) {
            throw new BusinessConflictException(
                    ErrorCode.CHANNEL_POST_INVALID_STATE, "Action is only allowed on published posts");
        }
        List<ChatChannelPostCommentDocument> allComments =
                commentRepository.findByPostIdOrderByCreatedAtAscIdAsc(postId);
        if (allComments.isEmpty()) {
            return List.of();
        }
        Set<UUID> rootIdsWithActiveReplies = new HashSet<>();
        for (ChatChannelPostCommentDocument comment : allComments) {
            if (!comment.isDeleted() && comment.getParentCommentId() != null) {
                rootIdsWithActiveReplies.add(comment.getParentCommentId());
            }
        }
        List<ChatChannelPostCommentDocument> visibleComments = allComments.stream()
                .filter(c -> !c.isDeleted()
                        || (c.getParentCommentId() == null && rootIdsWithActiveReplies.contains(c.getId())))
                .toList();
        return buildCommentResponses(visibleComments, viewerAccountId);
    }

    private CommentCreateResult createCommentInternal(
            AuthorizedChannelContext ctx,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostCommentCreateRequest request) {
        rejectViewerWrite(ctx, "VIEWER cannot comment on channel posts");
        ChatRoomDocument room = ctx.room();
        ChatChannelPostDocument post = requirePublishedPost(
                room.getId(), postId, "Cannot comment on a deleted post");
        if (post.getPostCategory() == ChatPostCategory.ANNOUNCEMENT) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Comments are disabled for announcement posts");
        }

        Optional<ChatChannelPostCommentDocument> existingOpt =
                commentRepository.findByPostIdAndClientCommentId(postId, request.clientCommentId());
        if (existingOpt.isPresent()) {
            return new CommentCreateResult(buildCommentResponse(existingOpt.get(), callerAccountId), false);
        }

        List<UUID> rawAttachmentIds = request.attachmentIds() == null
                ? List.of()
                : request.attachmentIds().stream().filter(Objects::nonNull).distinct().toList();
        boolean hasAttachments = !rawAttachmentIds.isEmpty();
        if (rawAttachmentIds.size() > MAX_COMMENT_ATTACHMENTS) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_SIZE_EXCEEDED,
                    "A channel post comment can have at most " + MAX_COMMENT_ATTACHMENTS + " image attachment");
        }

        String normalizedContent = validateAndNormalizeCommentContent(request.content(), hasAttachments);

        UUID parentCommentId = null;
        UUID replyToCommentId = null;
        UUID replyToAccountId = null;
        if (request.replyToCommentId() != null) {
            ChatChannelPostCommentDocument target = commentRepository
                    .findByIdAndPostIdAndChannelId(request.replyToCommentId(), postId, room.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Target comment was not found"));
            if (target.isDeleted()) {
                throw new BusinessConflictException(
                        ErrorCode.CHANNEL_POST_DELETED, "Cannot reply to a deleted comment");
            }
            parentCommentId = target.getParentCommentId() != null ? target.getParentCommentId() : target.getId();
            replyToCommentId = target.getId();
            replyToAccountId = target.getAuthorAccountId();
        }

        UUID newCommentId = UUID.randomUUID();
        List<ChatAttachmentSummaryResponse> attachedSummaries = List.of();
        if (hasAttachments) {
            if (attachmentService == null) {
                throw new UnsupportedOperationException("Chat attachment service is not configured");
            }
            attachedSummaries = attachmentService.attachToTarget(
                    room.getId(),
                    callerAccountId,
                    ChatAttachmentTargetType.CHANNEL_POST_COMMENT,
                    newCommentId,
                    rawAttachmentIds);
        }

        Instant now = Instant.now();
        ChatChannelPostCommentDocument comment = new ChatChannelPostCommentDocument();
        comment.setId(newCommentId);
        comment.setPostId(postId);
        comment.setChannelId(room.getId());
        comment.setProjectId(room.getProjectId());
        comment.setAuthorAccountId(callerAccountId);
        comment.setClientCommentId(request.clientCommentId());
        comment.setContent(normalizedContent);
        comment.setParentCommentId(parentCommentId);
        comment.setReplyToCommentId(replyToCommentId);
        comment.setReplyToAccountId(replyToAccountId);
        comment.setAttachmentIds(
                attachedSummaries.stream().map(ChatAttachmentSummaryResponse::attachmentId).toList());
        comment.setCreatedAt(now);

        ChatChannelPostCommentDocument saved;
        try {
            saved = commentRepository.save(comment);
        } catch (DuplicateKeyException ex) {
            ChatChannelPostCommentDocument retryExisting = commentRepository
                    .findByPostIdAndClientCommentId(postId, request.clientCommentId())
                    .orElseThrow(() -> ex);
            return new CommentCreateResult(buildCommentResponse(retryExisting, callerAccountId), false);
        }

        touchRoomUpdatedAt(room, now);
        ChatChannelPostCommentResponse response = buildCommentResponse(saved, callerAccountId);
        long count = commentRepository.countByPostIdAndDeletedAtIsNull(postId);
        publishCommentEvent(room, ChatEventType.POST_COMMENT_CREATED, postId, saved.getId(), count, response);
        publishCommentReplyNotification(room, postId, saved, callerAccountId, attachedSummaries, now);
        return new CommentCreateResult(response, true);
    }

    private ChatChannelPostCommentResponse updateCommentInternal(
            AuthorizedChannelContext ctx,
            UUID postId,
            UUID commentId,
            UUID callerAccountId,
            ChatChannelPostCommentUpdateRequest request) {
        rejectViewerWrite(ctx, "VIEWER cannot edit channel comments");
        ChatRoomDocument room = ctx.room();
        ChatChannelPostDocument post = requirePublishedPost(room.getId(), postId, "Post has been deleted");
        if (post.getPostCategory() == ChatPostCategory.ANNOUNCEMENT) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Comments are disabled for announcement posts");
        }
        ChatChannelPostCommentDocument comment = commentRepository
                .findByIdAndPostIdAndChannelId(commentId, postId, room.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Comment was not found"));
        if (comment.isDeleted()) {
            throw new BusinessConflictException(ErrorCode.CHANNEL_POST_DELETED, "Comment has been deleted");
        }
        if (!callerAccountId.equals(comment.getAuthorAccountId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the author can edit this comment");
        }

        boolean hasAttachments = comment.getAttachmentIds() != null && !comment.getAttachmentIds().isEmpty();
        String normalizedContent = validateAndNormalizeCommentContent(request.content(), hasAttachments);
        Instant now = Instant.now();
        comment.setContent(normalizedContent);
        comment.setEditedAt(now);
        ChatChannelPostCommentDocument saved = commentRepository.save(comment);
        ChatChannelPostCommentResponse response = buildCommentResponse(saved, callerAccountId);
        long count = commentRepository.countByPostIdAndDeletedAtIsNull(postId);
        publishCommentEvent(room, ChatEventType.POST_COMMENT_UPDATED, postId, saved.getId(), count, response);
        return response;
    }

    private void deleteCommentInternal(
            AuthorizedChannelContext ctx,
            UUID postId,
            UUID commentId,
            UUID callerAccountId,
            boolean projectScoped) {
        rejectViewerWrite(ctx, "VIEWER cannot delete channel comments");
        ChatRoomDocument room = ctx.room();
        ChatChannelPostDocument post = requirePublishedPost(room.getId(), postId, "Post has been deleted");
        if (post.getPostCategory() == ChatPostCategory.ANNOUNCEMENT) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Comments are disabled for announcement posts");
        }
        ChatChannelPostCommentDocument comment = commentRepository
                .findByIdAndPostIdAndChannelId(commentId, postId, room.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Comment was not found"));
        if (comment.isDeleted()) {
            throw new BusinessConflictException(ErrorCode.CHANNEL_POST_DELETED, "Comment has already been deleted");
        }
        boolean isAuthor = callerAccountId.equals(comment.getAuthorAccountId());
        boolean isModerator = projectScoped
                ? (ctx.projectRole() == ProjectRole.OWNER || ctx.projectRole() == ProjectRole.ADMIN)
                : ctx.member().getRoomRole() == ChatRoomRole.ADMIN;
        if (!isAuthor && !isModerator) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to delete this comment");
        }

        Instant now = Instant.now();
        comment.setDeletedAt(now);
        comment.setDeletedBy(callerAccountId);
        ChatChannelPostCommentDocument saved = commentRepository.save(comment);
        if (comment.getAttachmentIds() != null && !comment.getAttachmentIds().isEmpty() && attachmentService != null) {
            attachmentService.markDeletedByTarget(ChatAttachmentTargetType.CHANNEL_POST_COMMENT, saved.getId());
        }
        boolean keepPlaceholder = saved.getParentCommentId() == null
                && commentRepository.existsByPostIdAndParentCommentIdAndDeletedAtIsNull(postId, commentId);
        ChatChannelPostCommentResponse placeholder =
                keepPlaceholder ? buildCommentResponse(saved, callerAccountId) : null;
        long count = commentRepository.countByPostIdAndDeletedAtIsNull(postId);
        publishCommentEvent(room, ChatEventType.POST_COMMENT_DELETED, postId, saved.getId(), count, placeholder);
    }

    private ChatChannelPostCommentReactionResponse upsertCommentReactionInternal(
            AuthorizedChannelContext ctx,
            UUID postId,
            UUID commentId,
            UUID callerAccountId,
            ChatChannelPostReactionRequest request) {
        rejectViewerWrite(ctx, "VIEWER cannot react to channel comments");
        ChatRoomDocument room = ctx.room();
        ChatChannelPostDocument post =
                requirePublishedPost(room.getId(), postId, "Cannot react to a comment on a deleted post");
        if (post.getPostCategory() == ChatPostCategory.ANNOUNCEMENT) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Comments are disabled for announcement posts");
        }
        ChatChannelPostCommentDocument comment = commentRepository
                .findByIdAndPostIdAndChannelId(commentId, postId, room.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Comment was not found"));
        if (comment.isDeleted()) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Cannot react to a deleted comment");
        }

        Map<String, ChatPostReactionType> reactions = comment.getReactions() == null
                ? new LinkedHashMap<>()
                : new LinkedHashMap<>(comment.getReactions());
        String key = callerAccountId.toString();
        ChatPostReactionType previous = reactions.get(key);
        boolean changed = previous != request.reactionType();
        if (changed) {
            reactions.put(key, request.reactionType());
            comment.setReactions(reactions);
            commentRepository.save(comment);
        }

        Map<ChatPostReactionType, Long> counts = countCommentReactions(reactions);
        if (changed) {
            publishCommentReactionChangedEvent(room, postId, commentId, callerAccountId, request.reactionType(), counts);
        }
        return new ChatChannelPostCommentReactionResponse(postId, commentId, counts, request.reactionType());
    }

    private void removeCommentReactionInternal(
            AuthorizedChannelContext ctx, UUID postId, UUID commentId, UUID callerAccountId) {
        rejectViewerWrite(ctx, "VIEWER cannot remove reactions on channel comments");
        ChatRoomDocument room = ctx.room();
        ChatChannelPostDocument post =
                requirePublishedPost(room.getId(), postId, "Cannot react to a comment on a deleted post");
        if (post.getPostCategory() == ChatPostCategory.ANNOUNCEMENT) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Comments are disabled for announcement posts");
        }
        ChatChannelPostCommentDocument comment = commentRepository
                .findByIdAndPostIdAndChannelId(commentId, postId, room.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Comment was not found"));
        if (comment.isDeleted()) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Cannot react to a deleted comment");
        }

        if (comment.getReactions() == null || comment.getReactions().isEmpty()) {
            return;
        }
        Map<String, ChatPostReactionType> reactions = new LinkedHashMap<>(comment.getReactions());
        ChatPostReactionType removed = reactions.remove(callerAccountId.toString());
        if (removed != null) {
            comment.setReactions(reactions);
            commentRepository.save(comment);
            Map<ChatPostReactionType, Long> counts = countCommentReactions(reactions);
            publishCommentReactionChangedEvent(room, postId, commentId, callerAccountId, null, counts);
        }
    }

    private static Map<ChatPostReactionType, Long> countCommentReactions(
            Map<String, ChatPostReactionType> reactions) {
        if (reactions == null || reactions.isEmpty()) {
            return Map.of();
        }
        Map<ChatPostReactionType, Long> counts = new EnumMap<>(ChatPostReactionType.class);
        for (ChatPostReactionType type : reactions.values()) {
            if (type != null) {
                counts.merge(type, 1L, Long::sum);
            }
        }
        return counts;
    }

    private void publishCommentReactionChangedEvent(
            ChatRoomDocument room,
            UUID postId,
            UUID commentId,
            UUID actorAccountId,
            ChatPostReactionType reactionType,
            Map<ChatPostReactionType, Long> counts) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("postId", postId);
        data.put("commentId", commentId);
        data.put("actorAccountId", actorAccountId);
        data.put("reactionType", reactionType != null ? reactionType.name() : null);
        data.put("reactionCounts", counts);
        publishRoomEventSafe(room, ChatEventType.POST_COMMENT_REACTION_CHANGED, data);
    }

    private ChatChannelPostCommentResponse buildCommentResponse(
            ChatChannelPostCommentDocument comment, UUID viewerAccountId) {
        return buildCommentResponses(List.of(comment), viewerAccountId).getFirst();
    }

    private List<ChatChannelPostCommentResponse> buildCommentResponses(
            List<ChatChannelPostCommentDocument> comments, UUID viewerAccountId) {
        if (comments.isEmpty()) {
            return List.of();
        }
        Set<UUID> accountIds = new HashSet<>();
        Set<UUID> activeWithAttachments = new HashSet<>();
        for (ChatChannelPostCommentDocument comment : comments) {
            if (comment.getAuthorAccountId() != null) {
                accountIds.add(comment.getAuthorAccountId());
            }
            if (comment.getReplyToAccountId() != null) {
                accountIds.add(comment.getReplyToAccountId());
            }
            if (!comment.isDeleted()
                    && comment.getAttachmentIds() != null
                    && !comment.getAttachmentIds().isEmpty()) {
                activeWithAttachments.add(comment.getId());
            }
        }
        Map<UUID, AccountSummary> accounts =
                accountIds.isEmpty() ? Map.of() : accountQueryService.findAccountSummariesByIds(accountIds);
        Map<UUID, List<ChatAttachmentSummaryResponse>> attachmentsByComment =
                (!activeWithAttachments.isEmpty() && attachmentService != null)
                        ? attachmentService.findSummariesByTargets(
                                ChatAttachmentTargetType.CHANNEL_POST_COMMENT, activeWithAttachments)
                        : Map.of();

        return comments.stream()
                .map(c -> toCommentResponse(
                        c,
                        accounts.get(c.getAuthorAccountId()),
                        c.getReplyToAccountId() != null ? accounts.get(c.getReplyToAccountId()) : null,
                        c.isDeleted() ? List.of() : attachmentsByComment.getOrDefault(c.getId(), List.of()),
                        viewerAccountId))
                .toList();
    }

    private void publishCommentReplyNotification(
            ChatRoomDocument room,
            UUID postId,
            ChatChannelPostCommentDocument savedComment,
            UUID actorAccountId,
            List<ChatAttachmentSummaryResponse> attachments,
            Instant occurredAt) {
        UUID recipientId = savedComment.getReplyToAccountId();
        if (applicationEventPublisher == null
                || recipientId == null
                || Objects.equals(recipientId, actorAccountId)) {
            return;
        }
        Optional<ChatRoomMemberDocument> recipientMember = memberRepository
                .findByRoomIdAndAccountIdAndStatus(room.getId(), recipientId, ChatMemberStatus.ACTIVE);
        if (recipientMember.isEmpty() || recipientMember.get().isMuted()) {
            return;
        }
        String preview = StringUtils.hasText(savedComment.getContent())
                ? savedComment.getContent()
                : (attachments != null && !attachments.isEmpty()
                        ? attachments.getFirst().originalFilename()
                        : null);
        if (preview != null && preview.length() > MAX_NOTIFICATION_PREVIEW_CHARS) {
            preview = preview.substring(0, MAX_NOTIFICATION_PREVIEW_CHARS - 3) + "...";
        }
        applicationEventPublisher.publishEvent(new ChatNotificationRequestedEvent(
                "CHAT_COMMENT_REPLY",
                room.getProjectId(),
                actorAccountId,
                "CHANNEL_POST",
                postId,
                room.getId(),
                "CHANNEL",
                room.getName(),
                preview,
                Set.of(recipientId),
                occurredAt));
    }

    private static String validateAndNormalizeCommentContent(String rawContent, boolean allowBlank) {
        if (rawContent == null) {
            if (allowBlank) {
                return null;
            }
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Comment content is required");
        }
        String trimmed = rawContent.trim();
        if (trimmed.isEmpty()) {
            if (allowBlank) {
                return null;
            }
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Comment content must not be blank");
        }
        if (trimmed.indexOf('\u0000') >= 0) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Comment content must not contain NUL bytes");
        }
        if (trimmed.codePointCount(0, trimmed.length()) > MAX_COMMENT_CODE_POINTS) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Comment content must not exceed 2000 characters");
        }
        return trimmed;
    }

    private static ChatChannelPostCommentResponse toCommentResponse(
            ChatChannelPostCommentDocument comment,
            AccountSummary author,
            AccountSummary replyToAuthor,
            List<ChatAttachmentSummaryResponse> attachments,
            UUID viewerAccountId) {
        boolean deleted = comment.isDeleted();
        Map<ChatPostReactionType, Long> reactionCounts =
                deleted ? Map.of() : countCommentReactions(comment.getReactions());
        ChatPostReactionType myReaction = (!deleted && viewerAccountId != null && comment.getReactions() != null)
                ? comment.getReactions().get(viewerAccountId.toString())
                : null;
        return new ChatChannelPostCommentResponse(
                comment.getId(),
                comment.getPostId(),
                comment.getChannelId(),
                comment.getProjectId(),
                comment.getAuthorAccountId(),
                author != null ? author.displayName() : null,
                author != null ? author.avatarUrl() : null,
                comment.getClientCommentId(),
                deleted ? null : comment.getContent(),
                deleted ? null : comment.getEditedAt(),
                comment.getCreatedAt(),
                comment.getParentCommentId(),
                comment.getReplyToCommentId(),
                comment.getReplyToAccountId(),
                replyToAuthor != null ? replyToAuthor.displayName() : null,
                deleted || attachments == null ? List.of() : attachments,
                deleted,
                reactionCounts,
                myReaction);
    }

    private void publishCommentEvent(
            ChatRoomDocument room,
            ChatEventType eventType,
            UUID postId,
            UUID commentId,
            long commentCount,
            ChatChannelPostCommentResponse comment) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("postId", postId);
        data.put("commentId", commentId);
        data.put("commentCount", commentCount);
        if (comment != null) {
            data.put("comment", comment);
        }
        publishRoomEventSafe(room, eventType, data);
    }

    private ChatChannelPostDocument requirePublishedPost(UUID roomId, UUID postId, String deletedMessage) {
        ChatChannelPostDocument post = postRepository
                .findByIdAndChannelId(postId, roomId)
                .orElseThrow(() -> new ResourceNotFoundException("Channel post was not found"));
        if (post.isDeleted()) {
            throw new BusinessConflictException(ErrorCode.CHANNEL_POST_DELETED, deletedMessage);
        }
        if (!post.isPublished()) {
            throw new BusinessConflictException(
                    ErrorCode.CHANNEL_POST_INVALID_STATE, "Action is only allowed on published posts");
        }
        return post;
    }

    private static boolean isChannelOwner(AuthorizedChannelContext ctx) {
        return ctx.room().getProjectId() != null
                ? ctx.projectRole() == ProjectRole.OWNER
                : ctx.member().getRoomRole() == ChatRoomRole.ADMIN;
    }

    private static ChatChannelPostStatus resolveTargetCreateStatus(ChatChannelPostStatus requestedStatus) {
        if (requestedStatus == null || requestedStatus == ChatChannelPostStatus.PUBLISHED) {
            return ChatChannelPostStatus.PUBLISHED;
        }
        if (requestedStatus == ChatChannelPostStatus.DRAFT || requestedStatus == ChatChannelPostStatus.SCHEDULED) {
            return requestedStatus;
        }
        throw new AppException(
                ErrorCode.VALIDATION_FAILED, "publicationStatus must be PUBLISHED, DRAFT, or SCHEDULED");
    }

    private static ValidatedSchedule validateScheduleInput(Instant scheduledAt, String rawTimezone) {
        if (scheduledAt == null || !scheduledAt.isAfter(Instant.now())) {
            throw new AppException(
                    ErrorCode.INVALID_SCHEDULE_TIME, "Scheduled publication time must be in the future");
        }
        return new ValidatedSchedule(scheduledAt, validateScheduleTimezone(rawTimezone));
    }

    private static String validateScheduleTimezone(String rawTimezone) {
        if (rawTimezone == null || rawTimezone.isBlank()) {
            return "UTC";
        }
        String trimmed = rawTimezone.trim();
        try {
            return ZoneId.of(trimmed).getId();
        } catch (DateTimeException ex) {
            throw new AppException(ErrorCode.INVALID_SCHEDULE_TIME, "Invalid IANA timezone: " + trimmed);
        }
    }

    private record ValidatedSchedule(Instant scheduledAt, String timezone) {
    }

    private static void rejectViewerWrite(AuthorizedChannelContext ctx, String message) {
        if (ctx.projectRole() == ProjectRole.VIEWER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
        }
    }
}
