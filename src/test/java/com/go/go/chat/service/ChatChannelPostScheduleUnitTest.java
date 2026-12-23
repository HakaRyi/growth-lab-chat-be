package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatChannelScheduleProperties;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatChannelPostPreviewQuery;
import com.go.go.chat.contract.ChatNotificationRequestedEvent;
import com.go.go.chat.contract.ChatPostCategory;
import com.go.go.chat.dto.ChatChannelPostCreateRequest;
import com.go.go.chat.dto.ChatChannelPostReactionRequest;
import com.go.go.chat.dto.ChatChannelPostResponse;
import com.go.go.chat.dto.ChatChannelPostScheduleRequest;
import com.go.go.chat.entities.ChatChannelPostDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatChannelPostStatus;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatPostReactionType;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChannelAccessPolicy;
import com.go.go.chat.policy.ChatChannelPostValidatorImpl;
import com.go.go.chat.repository.ChatChannelPostCommentRepository;
import com.go.go.chat.repository.ChatChannelPostReactionRepository;
import com.go.go.chat.repository.ChatChannelPostRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.service.ChatChannelPostService.PostCreateResult;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.ErrorCode;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.common.authorization.ProjectAccessService.ProjectAccessSnapshot;
import com.go.go.common.authorization.ProjectAccessService.ProjectActiveMember;
import com.go.go.common.authorization.ProjectAccessService.ProjectDefaultChannelSeed;
import com.go.go.exception.AppException;
import com.go.go.exception.BusinessConflictException;
import com.go.go.project.enums.ProjectRole;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class ChatChannelPostScheduleUnitTest {

    private AccountQueryService accountQueryService;
    private ProjectAccessService projectAccessService;
    private ChatRoomRepository roomRepository;
    private ChatRoomMemberRepository memberRepository;
    private ChatChannelPostRepository postRepository;
    private ChatRoomSequenceRepository sequenceRepository;
    private ChatRealtimePublisher realtimePublisher;
    private ApplicationEventPublisher applicationEventPublisher;
    private SimpleMeterRegistry meterRegistry;
    private ChatChannelScheduleProperties scheduleProperties;
    private ChatChannelPostServiceImpl postService;
    private ChatChannelPostScheduleServiceImpl scheduleService;

    private UUID projectId;
    private UUID channelId;
    private UUID ownerId;
    private UUID memberId;
    private ChatRoomDocument projectChannel;

    @BeforeEach
    void setUp() {
        accountQueryService = mock(AccountQueryService.class);
        projectAccessService = mock(ProjectAccessService.class);
        roomRepository = mock(ChatRoomRepository.class);
        memberRepository = mock(ChatRoomMemberRepository.class);
        postRepository = mock(ChatChannelPostRepository.class);
        sequenceRepository = mock(ChatRoomSequenceRepository.class);
        realtimePublisher = mock(ChatRealtimePublisher.class);
        applicationEventPublisher = mock(ApplicationEventPublisher.class);
        meterRegistry = new SimpleMeterRegistry();
        ChatMetrics chatMetrics = new ChatMetrics(meterRegistry);

        scheduleProperties = new ChatChannelScheduleProperties();
        scheduleProperties.setBatchSize(10);
        scheduleProperties.setMaxRetries(3);
        scheduleProperties.setInitialBackoffMs(50L);
        scheduleProperties.setLeaseDurationMs(60_000L);

        ChannelAccessPolicy policy = new ChannelAccessPolicy(
                accountQueryService, projectAccessService, roomRepository, memberRepository);
        postService = new ChatChannelPostServiceImpl(
                policy,
                new ChatChannelPostValidatorImpl(),
                mock(ChatChannelPostPreviewQuery.class),
                accountQueryService,
                projectAccessService,
                roomRepository,
                memberRepository,
                postRepository,
                mock(ChatChannelPostReactionRepository.class),
                mock(ChatChannelPostCommentRepository.class),
                mock(ChatMessageRepository.class),
                sequenceRepository,
                new ChatLastActivityService(sequenceRepository),
                realtimePublisher,
                chatMetrics,
                null,
                applicationEventPublisher);
        scheduleService = new ChatChannelPostScheduleServiceImpl(
                postRepository,
                roomRepository,
                memberRepository,
                projectAccessService,
                accountQueryService,
                postService,
                applicationEventPublisher,
                scheduleProperties,
                chatMetrics);

        projectId = UUID.randomUUID();
        channelId = UUID.randomUUID();
        ownerId = UUID.randomUUID();
        memberId = UUID.randomUUID();

        projectChannel = new ChatRoomDocument();
        projectChannel.setId(channelId);
        projectChannel.setProjectId(projectId);
        projectChannel.setRoomType(ChatRoomType.CHANNEL);
        projectChannel.setStatus(ChatRoomStatus.ACTIVE);
        projectChannel.setName("announcements");

        when(accountQueryService.isAccountEnabled(ownerId)).thenReturn(true);
        when(accountQueryService.isAccountEnabled(memberId)).thenReturn(true);
        when(accountQueryService.findEnabledAccount(any()))
                .thenAnswer(inv -> Optional.of(new AccountSummary(
                        inv.getArgument(0), "user@example.test", "User", null, true)));
        when(projectAccessService.findProjectAccessSnapshot(projectId, ownerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, ownerId, ProjectRole.OWNER, false)));
        when(projectAccessService.findProjectAccessSnapshot(projectId, memberId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, memberId, ProjectRole.MEMBER, false)));
        when(roomRepository.findByIdAndProjectIdAndRoomType(channelId, projectId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(projectChannel));
        when(roomRepository.findById(channelId)).thenReturn(Optional.of(projectChannel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, ownerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(activeMember(ownerId, ChatRoomRole.ADMIN)));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, memberId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(activeMember(memberId, ChatRoomRole.MEMBER)));
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(channelId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(activeMember(ownerId, ChatRoomRole.ADMIN), activeMember(memberId, ChatRoomRole.MEMBER)));
        when(postRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void draftLifecycle_savesWithoutPublishingAndEnforcesAuthorOnlyPermissions() {
        ChatChannelPostCreateRequest createDraft = new ChatChannelPostCreateRequest(
                UUID.randomUUID(),
                "Release Draft",
                ChatPostCategory.GENERAL,
                "Draft content",
                null,
                null,
                null,
                null,
                ChatChannelPostStatus.DRAFT,
                null,
                "Asia/Ho_Chi_Minh");

        PostCreateResult created = postService.createProjectPost(projectId, channelId, memberId, createDraft);

        assertThat(created.created()).isTrue();
        assertThat(created.post().publicationStatus()).isEqualTo(ChatChannelPostStatus.DRAFT);
        assertThat(created.post().scheduleTimezone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(created.post().publishedAt()).isNull();
        verify(sequenceRepository, never()).nextSequence(any());
        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());
        verify(applicationEventPublisher, never()).publishEvent(any());

        ChatChannelPostDocument persistedDraft = samplePost(created.post().postId(), memberId, ChatChannelPostStatus.DRAFT);
        when(postRepository.findByIdAndChannelId(created.post().postId(), channelId))
                .thenReturn(Optional.of(persistedDraft));

        // Even Project OWNER cannot delete another author's DRAFT (Open Product Decisions / AC-02).
        assertThatThrownBy(() -> postService.deleteProjectPost(projectId, channelId, created.post().postId(), ownerId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // Reactions/comments/pin are rejected on DRAFT posts.
        assertThatThrownBy(() -> postService.upsertProjectPostReaction(
                        projectId,
                        channelId,
                        created.post().postId(),
                        memberId,
                        new ChatChannelPostReactionRequest(ChatPostReactionType.LIKE)))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(ex -> ((BusinessConflictException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CHANNEL_POST_INVALID_STATE);

        // Author deletes own draft cleanly without WS broadcast.
        ChatChannelPostResponse deleted =
                postService.deleteProjectPost(projectId, channelId, created.post().postId(), memberId);
        assertThat(deleted.deleted()).isTrue();
        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());
    }

    @Test
    void schedulingValidation_rejectsPastTimeAndInvalidTimezone_andAllowsCancelToDraft() {
        UUID draftId = UUID.randomUUID();
        ChatChannelPostDocument draft = samplePost(draftId, memberId, ChatChannelPostStatus.DRAFT);
        when(postRepository.findByIdAndChannelId(draftId, channelId)).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> postService.scheduleProjectPost(
                        projectId,
                        channelId,
                        draftId,
                        memberId,
                        new ChatChannelPostScheduleRequest(Instant.now().minusSeconds(60), "Asia/Ho_Chi_Minh")))
                .isInstanceOf(AppException.class)
                .extracting(ex -> ((AppException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_SCHEDULE_TIME);

        assertThatThrownBy(() -> postService.scheduleProjectPost(
                        projectId,
                        channelId,
                        draftId,
                        memberId,
                        new ChatChannelPostScheduleRequest(Instant.now().plusSeconds(300), "Invalid/Zone")))
                .isInstanceOf(AppException.class)
                .extracting(ex -> ((AppException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_SCHEDULE_TIME);

        Instant futureTime = Instant.now().plusSeconds(600);
        ChatChannelPostResponse scheduled = postService.scheduleProjectPost(
                projectId,
                channelId,
                draftId,
                memberId,
                new ChatChannelPostScheduleRequest(futureTime, "Asia/Ho_Chi_Minh"));
        assertThat(scheduled.publicationStatus()).isEqualTo(ChatChannelPostStatus.SCHEDULED);
        assertThat(scheduled.scheduledAt()).isEqualTo(futureTime);
        assertThat(scheduled.scheduleTimezone()).isEqualTo("Asia/Ho_Chi_Minh");

        ChatChannelPostResponse canceled = postService.cancelProjectPostSchedule(projectId, channelId, draftId, memberId);
        assertThat(canceled.publicationStatus()).isEqualTo(ChatChannelPostStatus.DRAFT);
        assertThat(canceled.scheduledAt()).isNull();
    }

    @Test
    void workerPublishesDuePostOnce_andRechecksChannelAndProjectArchivedStates() {
        ChatChannelPostDocument duePost = samplePost(UUID.randomUUID(), memberId, ChatChannelPostStatus.PUBLISHING);
        when(postRepository.claimNextDueScheduledPost(any(), any()))
                .thenReturn(Optional.of(duePost))
                .thenReturn(Optional.empty());
        when(projectAccessService.findProjectDefaultChannelSeed(projectId))
                .thenReturn(Optional.of(new ProjectDefaultChannelSeed(
                        projectId,
                        null,
                        List.of(
                                new ProjectActiveMember(ownerId, ProjectRole.OWNER),
                                new ProjectActiveMember(memberId, ProjectRole.MEMBER)))));
        when(sequenceRepository.nextSequence(channelId)).thenReturn(7L);

        int published = scheduleService.processDueScheduledPosts();
        assertThat(published).isEqualTo(1);
        assertThat(duePost.getPublicationStatus()).isEqualTo(ChatChannelPostStatus.PUBLISHED);
        assertThat(duePost.getPublishedAt()).isNotNull();
        assertThat(meterRegistry.counter("chat.channel.schedule.published").count()).isEqualTo(1.0);
        verify(realtimePublisher).publishToRoom(eq(channelId), eq(projectId), any());

        // Archived Channel (AC-09) -> PUBLISH_FAILED
        projectChannel.setStatus(ChatRoomStatus.ARCHIVED);
        projectChannel.setArchivedAt(Instant.now());
        ChatChannelPostDocument archivedChanPost = samplePost(UUID.randomUUID(), memberId, ChatChannelPostStatus.PUBLISHING);
        when(postRepository.claimNextDueScheduledPost(any(), any()))
                .thenReturn(Optional.of(archivedChanPost))
                .thenReturn(Optional.empty());

        assertThat(scheduleService.processDueScheduledPosts()).isZero();
        assertThat(archivedChanPost.getPublicationStatus()).isEqualTo(ChatChannelPostStatus.PUBLISH_FAILED);
        assertThat(archivedChanPost.getPublishFailureReason()).isEqualTo("CHANNEL_ARCHIVED");
        assertThat(meterRegistry.counter("chat.channel.schedule.failed", "reason", "CHANNEL_ARCHIVED").count())
                .isEqualTo(1.0);

        // Archived Project (AC-10) -> PUBLISH_FAILED
        projectChannel.setStatus(ChatRoomStatus.ACTIVE);
        projectChannel.setArchivedAt(null);
        when(projectAccessService.findProjectDefaultChannelSeed(projectId))
                .thenReturn(Optional.of(new ProjectDefaultChannelSeed(
                        projectId,
                        Instant.now(),
                        List.of(new ProjectActiveMember(ownerId, ProjectRole.OWNER)))));
        ChatChannelPostDocument archivedProjPost = samplePost(UUID.randomUUID(), memberId, ChatChannelPostStatus.PUBLISHING);
        when(postRepository.claimNextDueScheduledPost(any(), any()))
                .thenReturn(Optional.of(archivedProjPost))
                .thenReturn(Optional.empty());

        assertThat(scheduleService.processDueScheduledPosts()).isZero();
        assertThat(archivedProjPost.getPublicationStatus()).isEqualTo(ChatChannelPostStatus.PUBLISH_FAILED);
        assertThat(archivedProjPost.getPublishFailureReason()).isEqualTo("PROJECT_ARCHIVED");
    }

    @Test
    void workerMovesPostToActionRequiredAndNotifiesOwnerWhenAuthorRemoved() {
        ChatChannelPostDocument scheduledPost =
                samplePost(UUID.randomUUID(), memberId, ChatChannelPostStatus.PUBLISHING);
        scheduledPost.setTitle("Scheduled Announcement");

        when(postRepository.claimNextDueScheduledPost(any(), any()))
                .thenReturn(Optional.of(scheduledPost))
                .thenReturn(Optional.empty());
        when(projectAccessService.findProjectDefaultChannelSeed(projectId))
                .thenReturn(Optional.of(new ProjectDefaultChannelSeed(
                        projectId,
                        null,
                        List.of(
                                new ProjectActiveMember(ownerId, ProjectRole.OWNER),
                                new ProjectActiveMember(memberId, ProjectRole.MEMBER)))));
        // Author was removed from the Channel before publication time!
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, memberId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.empty());

        int published = scheduleService.processDueScheduledPosts();
        assertThat(published).isZero();
        assertThat(scheduledPost.getPublicationStatus()).isEqualTo(ChatChannelPostStatus.ACTION_REQUIRED);
        assertThat(scheduledPost.getNextPublishAttemptAt()).isNull();
        assertThat(scheduledPost.getPublishFailureReason()).isEqualTo("AUTHOR_REMOVED_OR_UNAUTHORIZED");
        assertThat(meterRegistry.counter("chat.channel.schedule.action_required").count()).isEqualTo(1.0);
        verify(sequenceRepository, never()).nextSequence(any());

        ArgumentCaptor<ChatNotificationRequestedEvent> eventCaptor =
                ArgumentCaptor.forClass(ChatNotificationRequestedEvent.class);
        verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
        ChatNotificationRequestedEvent notif = eventCaptor.getValue();
        assertThat(notif.eventType()).isEqualTo("CHAT_SCHEDULED_POST_ACTION_REQUIRED");
        assertThat(notif.recipientAccountIds()).containsExactly(ownerId);
        assertThat(notif.targetId()).isEqualTo(scheduledPost.getId());
    }

    @Test
    void workerRetriesTransientErrorsWithBoundedAttemptsAndFixedBatchCutoff() {
        scheduleProperties.setBatchSize(2);
        scheduleProperties.setInitialBackoffMs(20L);
        ChatChannelPostDocument post = samplePost(UUID.randomUUID(), memberId, ChatChannelPostStatus.PUBLISHING);
        when(postRepository.claimNextDueScheduledPost(any(), any()))
                .thenReturn(Optional.of(post))
                .thenReturn(Optional.empty());
        when(projectAccessService.findProjectDefaultChannelSeed(projectId))
                .thenThrow(new IllegalStateException("Transient PostgreSQL timeout"));

        int published = scheduleService.processDueScheduledPosts();
        assertThat(published).isZero();
        assertThat(post.getPublicationStatus()).isEqualTo(ChatChannelPostStatus.SCHEDULED);
        assertThat(post.getPublishRetryCount()).isEqualTo(1);
        assertThat(post.getNextPublishAttemptAt()).isNotNull();

        ArgumentCaptor<Instant> cutoffCaptor = ArgumentCaptor.forClass(Instant.class);
        verify(postRepository, times(2)).claimNextDueScheduledPost(cutoffCaptor.capture(), any());
        assertThat(cutoffCaptor.getAllValues().get(0)).isEqualTo(cutoffCaptor.getAllValues().get(1));
    }

    private ChatRoomMemberDocument activeMember(UUID accountId, ChatRoomRole role) {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setId(UUID.randomUUID());
        member.setRoomId(channelId);
        member.setProjectId(projectId);
        member.setAccountId(accountId);
        member.setRoomRole(role);
        member.setStatus(ChatMemberStatus.ACTIVE);
        member.setJoinedAt(Instant.now());
        return member;
    }

    private ChatChannelPostDocument samplePost(UUID postId, UUID authorId, ChatChannelPostStatus status) {
        ChatChannelPostDocument post = new ChatChannelPostDocument();
        post.setId(postId);
        post.setChannelId(channelId);
        post.setProjectId(projectId);
        post.setAuthorAccountId(authorId);
        post.setClientPostId(UUID.randomUUID());
        post.setTitle("Sample");
        post.setPostCategory(ChatPostCategory.GENERAL);
        post.setContent("Body");
        post.setPublicationStatus(status);
        post.setCreatedAt(Instant.now());
        return post;
    }
}
