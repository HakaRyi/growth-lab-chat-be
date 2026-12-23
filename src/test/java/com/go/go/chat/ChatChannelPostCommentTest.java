package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatChannelPostPreviewQuery;
import com.go.go.chat.contract.ChatPostCategory;
import com.go.go.chat.dto.ChatChannelPostCommentCreateRequest;
import com.go.go.chat.dto.ChatChannelPostCommentResponse;
import com.go.go.chat.dto.ChatChannelPostCommentUpdateRequest;
import com.go.go.chat.dto.ChatChannelPostResponse;
import com.go.go.chat.entities.ChatChannelPostCommentDocument;
import com.go.go.chat.entities.ChatChannelPostDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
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
import com.go.go.chat.service.ChatChannelPostService.CommentCreateResult;
import com.go.go.chat.service.ChatChannelPostServiceImpl;
import com.go.go.chat.service.ChatLastActivityService;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.ErrorCode;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.common.authorization.ProjectAccessService.ProjectAccessSnapshot;
import com.go.go.exception.BusinessConflictException;
import com.go.go.project.enums.ProjectRole;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class ChatChannelPostCommentTest {

    private AccountQueryService accountQueryService;
    private ProjectAccessService projectAccessService;
    private ChatRoomRepository roomRepository;
    private ChatRoomMemberRepository memberRepository;
    private ChatChannelPostRepository postRepository;
    private ChatChannelPostReactionRepository reactionRepository;
    private ChatChannelPostCommentRepository commentRepository;
    private ChatRealtimePublisher realtimePublisher;
    private ChatChannelPostServiceImpl postService;

    private com.go.go.chat.service.ChatAttachmentService attachmentService;
    private org.springframework.context.ApplicationEventPublisher applicationEventPublisher;

    @BeforeEach
    void setUp() {
        accountQueryService = mock(AccountQueryService.class);
        projectAccessService = mock(ProjectAccessService.class);
        roomRepository = mock(ChatRoomRepository.class);
        memberRepository = mock(ChatRoomMemberRepository.class);
        postRepository = mock(ChatChannelPostRepository.class);
        reactionRepository = mock(ChatChannelPostReactionRepository.class);
        commentRepository = mock(ChatChannelPostCommentRepository.class);
        realtimePublisher = mock(ChatRealtimePublisher.class);
        attachmentService = mock(com.go.go.chat.service.ChatAttachmentService.class);
        applicationEventPublisher = mock(org.springframework.context.ApplicationEventPublisher.class);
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
                reactionRepository,
                commentRepository,
                mock(ChatMessageRepository.class),
                mock(ChatRoomSequenceRepository.class),
                mock(ChatLastActivityService.class),
                realtimePublisher,
                mock(ChatMetrics.class),
                attachmentService,
                applicationEventPublisher);
    }

    @Test
    void commentCrudAndPermissions_workAcrossAuthorAndOwner() {
        UUID projectId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID otherMemberId = UUID.randomUUID();
        UUID clientCommentId = UUID.randomUUID();

        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(channelId);
        room.setProjectId(projectId);
        room.setRoomType(ChatRoomType.CHANNEL);
        room.setStatus(ChatRoomStatus.ACTIVE);
        room.setName("general");

        ChatRoomMemberDocument ownerMem = activeMember(channelId, projectId, ownerId, ChatRoomRole.ADMIN);
        ChatRoomMemberDocument authorMem = activeMember(channelId, projectId, authorId, ChatRoomRole.MEMBER);
        ChatRoomMemberDocument otherMem = activeMember(channelId, projectId, otherMemberId, ChatRoomRole.MEMBER);

        ChatChannelPostDocument post = new ChatChannelPostDocument();
        post.setId(postId);
        post.setChannelId(channelId);
        post.setProjectId(projectId);
        post.setAuthorAccountId(ownerId);
        post.setPostCategory(ChatPostCategory.GENERAL);
        post.setContent("Hello channel");
        post.setCreatedAt(Instant.now());

        when(accountQueryService.isAccountEnabled(any())).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, ownerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, ownerId, ProjectRole.OWNER, false)));
        when(projectAccessService.findProjectAccessSnapshot(projectId, authorId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, authorId, ProjectRole.MEMBER, false)));
        when(projectAccessService.findProjectAccessSnapshot(projectId, otherMemberId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, otherMemberId, ProjectRole.MEMBER, false)));
        when(roomRepository.findByIdAndProjectIdAndRoomType(channelId, projectId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(room));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, ownerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(ownerMem));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, authorId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(authorMem));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, otherMemberId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(otherMem));
        when(postRepository.findByIdAndChannelId(postId, channelId)).thenReturn(Optional.of(post));
        when(accountQueryService.findEnabledAccount(authorId))
                .thenReturn(Optional.of(new AccountSummary(authorId, "a@go.dev", "Author", null, true)));
        when(accountQueryService.findAccountSummariesByIds(Set.of(ownerId)))
                .thenReturn(Map.of(ownerId, new AccountSummary(ownerId, "o@go.dev", "Owner", null, true)));
        when(accountQueryService.findAccountSummariesByIds(Set.of(authorId)))
                .thenReturn(Map.of(authorId, new AccountSummary(authorId, "a@go.dev", "Author", null, true)));
        when(commentRepository.save(any(ChatChannelPostCommentDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        when(commentRepository.countByPostIdAndDeletedAtIsNull(postId)).thenReturn(1L);

        CommentCreateResult created = postService.createProjectPostComment(
                projectId,
                channelId,
                postId,
                authorId,
                new ChatChannelPostCommentCreateRequest(clientCommentId, "  Nice post! 🚀 "));
        assertThat(created.created()).isTrue();
        assertThat(created.comment().content()).isEqualTo("Nice post! 🚀");
        verify(realtimePublisher).publishToRoom(any(), any(), any());

        // Idempotent retry
        ChatChannelPostCommentDocument savedDoc = new ChatChannelPostCommentDocument();
        savedDoc.setId(created.comment().commentId());
        savedDoc.setPostId(postId);
        savedDoc.setChannelId(channelId);
        savedDoc.setProjectId(projectId);
        savedDoc.setAuthorAccountId(authorId);
        savedDoc.setClientCommentId(clientCommentId);
        savedDoc.setContent("Nice post! 🚀");
        savedDoc.setCreatedAt(created.comment().createdAt());
        when(commentRepository.findByPostIdAndClientCommentId(postId, clientCommentId))
                .thenReturn(Optional.of(savedDoc));

        CommentCreateResult duplicate = postService.createProjectPostComment(
                projectId,
                channelId,
                postId,
                authorId,
                new ChatChannelPostCommentCreateRequest(clientCommentId, "Nice post! 🚀"));
        assertThat(duplicate.created()).isFalse();

        // Post response includes commentCount
        when(reactionRepository.findByPostIdIn(Set.of(postId))).thenReturn(List.of());
        when(commentRepository.findByPostIdInAndDeletedAtIsNull(Set.of(postId))).thenReturn(List.of(savedDoc));
        ChatChannelPostResponse postRes = postService.getProjectPost(projectId, channelId, postId, ownerId);
        assertThat(postRes.commentCount()).isEqualTo(1L);

        // Other member cannot edit or delete author's comment
        when(commentRepository.findByIdAndPostIdAndChannelId(savedDoc.getId(), postId, channelId))
                .thenReturn(Optional.of(savedDoc));
        assertThatThrownBy(() -> postService.updateProjectPostComment(
                        projectId,
                        channelId,
                        postId,
                        savedDoc.getId(),
                        otherMemberId,
                        new ChatChannelPostCommentUpdateRequest("hack")))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> postService.deleteProjectPostComment(
                        projectId, channelId, postId, savedDoc.getId(), otherMemberId))
                .isInstanceOf(ResponseStatusException.class);

        // Author updates, OWNER deletes
        ChatChannelPostCommentResponse updated = postService.updateProjectPostComment(
                projectId,
                channelId,
                postId,
                savedDoc.getId(),
                authorId,
                new ChatChannelPostCommentUpdateRequest("Edited comment"));
        assertThat(updated.content()).isEqualTo("Edited comment");
        assertThat(updated.editedAt()).isNotNull();

        postService.deleteProjectPostComment(projectId, channelId, postId, savedDoc.getId(), ownerId);
        assertThat(savedDoc.isDeleted()).isTrue();
        assertThat(savedDoc.getDeletedBy()).isEqualTo(ownerId);

        // Deleted post rejects new comments with CHANNEL_POST_DELETED
        post.setDeletedAt(Instant.now());
        assertThatThrownBy(() -> postService.createProjectPostComment(
                        projectId,
                        channelId,
                        postId,
                        authorId,
                        new ChatChannelPostCommentCreateRequest(UUID.randomUUID(), "late")))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(ex -> ((BusinessConflictException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CHANNEL_POST_DELETED);
    }

    @Test
    void announcementPostRejectsCreateAndUpdateComments() {
        UUID projectId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();

        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(channelId);
        room.setProjectId(projectId);
        room.setRoomType(ChatRoomType.CHANNEL);
        room.setStatus(ChatRoomStatus.ACTIVE);
        room.setName("General");

        ChatRoomMemberDocument authorMem = activeMember(channelId, projectId, authorId, ChatRoomRole.MEMBER);

        ChatChannelPostDocument announcement = new ChatChannelPostDocument();
        announcement.setId(postId);
        announcement.setChannelId(channelId);
        announcement.setProjectId(projectId);
        announcement.setAuthorAccountId(authorId);
        announcement.setPostCategory(ChatPostCategory.ANNOUNCEMENT);
        announcement.setContent("Release tonight");
        announcement.setCreatedAt(Instant.now());

        when(accountQueryService.isAccountEnabled(authorId)).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, authorId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, authorId, ProjectRole.MEMBER, false)));
        when(roomRepository.findByIdAndProjectIdAndRoomType(channelId, projectId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(room));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, authorId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(authorMem));
        when(postRepository.findByIdAndChannelId(postId, channelId)).thenReturn(Optional.of(announcement));

        assertThatThrownBy(() -> postService.createProjectPostComment(
                        projectId,
                        channelId,
                        postId,
                        authorId,
                        new ChatChannelPostCommentCreateRequest(UUID.randomUUID(), "Nice announcement")))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(ex -> ((BusinessConflictException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_CONFLICT);

        assertThatThrownBy(() -> postService.updateProjectPostComment(
                        projectId,
                        channelId,
                        postId,
                        UUID.randomUUID(),
                        authorId,
                        new ChatChannelPostCommentUpdateRequest("Edited")))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(ex -> ((BusinessConflictException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_CONFLICT);
    }

    @Test
    void replyToChildComment_flattensToRootAndPublishesNotification() {
        UUID projectId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();
        UUID rootAuthorId = UUID.randomUUID();
        UUID childAuthorId = UUID.randomUUID();
        UUID replierId = UUID.randomUUID();

        com.go.go.chat.entities.ChatRoomDocument channel = generalChannel(channelId, projectId, "General");
        com.go.go.chat.entities.ChatChannelPostDocument post = generalPost(postId, channelId, projectId, rootAuthorId);

        UUID rootCommentId = UUID.randomUUID();
        com.go.go.chat.entities.ChatChannelPostCommentDocument rootComment =
                commentDoc(rootCommentId, postId, channelId, projectId, rootAuthorId, "Root comment", null, null, null);
        UUID childCommentId = UUID.randomUUID();
        com.go.go.chat.entities.ChatChannelPostCommentDocument childComment = commentDoc(
                childCommentId, postId, channelId, projectId, childAuthorId, "First reply", rootCommentId, rootCommentId, rootAuthorId);

        ChatRoomMemberDocument replierMember = activeMember(channelId, projectId, replierId, ChatRoomRole.MEMBER);
        ChatRoomMemberDocument childAuthorMember = activeMember(channelId, projectId, childAuthorId, ChatRoomRole.MEMBER);
        childAuthorMember.setMuted(false);

        when(accountQueryService.isAccountEnabled(replierId)).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, replierId))
                .thenReturn(Optional.of(new ProjectAccessService.ProjectAccessSnapshot(
                        projectId, replierId, com.go.go.project.enums.ProjectRole.MEMBER, false)));
        when(roomRepository.findByIdAndProjectIdAndRoomType(
                        channelId, projectId, com.go.go.chat.enums.ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(channel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(
                        channelId, replierId, com.go.go.chat.enums.ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(replierMember));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(
                        channelId, childAuthorId, com.go.go.chat.enums.ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(childAuthorMember));
        when(postRepository.findByIdAndChannelId(postId, channelId)).thenReturn(Optional.of(post));
        when(commentRepository.findByIdAndPostIdAndChannelId(childCommentId, postId, channelId))
                .thenReturn(Optional.of(childComment));
        when(commentRepository.findByIdAndPostIdAndChannelId(rootCommentId, postId, channelId))
                .thenReturn(Optional.of(rootComment));
        when(commentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(accountQueryService.findAccountSummariesByIds(any())).thenReturn(java.util.Map.of(
                replierId, new AccountQueryService.AccountSummary(replierId, "Replier", "r@go.test", null, true),
                childAuthorId, new AccountQueryService.AccountSummary(childAuthorId, "Child Author", "c@go.test", null, true)));

        var created = postService.createProjectPostComment(
                projectId,
                channelId,
                postId,
                replierId,
                new ChatChannelPostCommentCreateRequest(UUID.randomUUID(), "Nested reply", childCommentId, null));

        assertThat(created.comment().parentCommentId()).isEqualTo(rootCommentId);
        assertThat(created.comment().replyToCommentId()).isEqualTo(childCommentId);
        assertThat(created.comment().replyToAuthorAccountId()).isEqualTo(childAuthorId);
        assertThat(created.comment().replyToAuthorDisplayName()).isEqualTo("Child Author");

        var eventCaptor = org.mockito.ArgumentCaptor.forClass(com.go.go.chat.contract.ChatNotificationRequestedEvent.class);
        verify(applicationEventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue().eventType()).isEqualTo("CHAT_COMMENT_REPLY");
        assertThat(eventCaptor.getValue().recipientAccountIds()).containsExactly(childAuthorId);

        // Muted recipient should not receive a notification
        childAuthorMember.setMuted(true);
        org.mockito.Mockito.clearInvocations(applicationEventPublisher);
        postService.createProjectPostComment(
                projectId,
                channelId,
                postId,
                replierId,
                new ChatChannelPostCommentCreateRequest(UUID.randomUUID(), "Muted reply", childCommentId, null));
        org.mockito.Mockito.verifyNoInteractions(applicationEventPublisher);

        // Replying to own comment should not publish a notification
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(
                        channelId, childAuthorId, com.go.go.chat.enums.ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(childAuthorMember));
        when(accountQueryService.isAccountEnabled(childAuthorId)).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, childAuthorId))
                .thenReturn(Optional.of(new ProjectAccessService.ProjectAccessSnapshot(
                        projectId, childAuthorId, com.go.go.project.enums.ProjectRole.MEMBER, false)));
        childAuthorMember.setMuted(false);
        postService.createProjectPostComment(
                projectId,
                channelId,
                postId,
                childAuthorId,
                new ChatChannelPostCommentCreateRequest(UUID.randomUUID(), "Self reply", childCommentId, null));
        org.mockito.Mockito.verifyNoInteractions(applicationEventPublisher);
    }

    @Test
    void commentWithSingleImageAttachment_allowsBlankContentAndRejectsInvalidCountOrEmpty() {
        UUID projectId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID attachmentId = UUID.randomUUID();

        com.go.go.chat.entities.ChatRoomDocument channel = generalChannel(channelId, projectId, "General");
        com.go.go.chat.entities.ChatChannelPostDocument post = generalPost(postId, channelId, projectId, authorId);
        ChatRoomMemberDocument member = activeMember(channelId, projectId, authorId, ChatRoomRole.MEMBER);

        when(accountQueryService.isAccountEnabled(authorId)).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, authorId))
                .thenReturn(Optional.of(new ProjectAccessService.ProjectAccessSnapshot(
                        projectId, authorId, com.go.go.project.enums.ProjectRole.MEMBER, false)));
        when(roomRepository.findByIdAndProjectIdAndRoomType(
                        channelId, projectId, com.go.go.chat.enums.ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(channel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(
                        channelId, authorId, com.go.go.chat.enums.ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(member));
        when(postRepository.findByIdAndChannelId(postId, channelId)).thenReturn(Optional.of(post));
        when(commentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(accountQueryService.findAccountSummariesByIds(any())).thenReturn(java.util.Map.of(
                authorId, new AccountQueryService.AccountSummary(authorId, "Author", "a@go.test", null, true)));

        var summary = new com.go.go.chat.contract.ChatAttachmentSummaryResponse(
                attachmentId,
                "photo.png",
                "image/png",
                com.go.go.chat.enums.ChatAttachmentMediaKind.IMAGE,
                1024L);
        when(attachmentService.attachToTarget(
                        org.mockito.ArgumentMatchers.eq(channelId),
                        org.mockito.ArgumentMatchers.eq(authorId),
                        org.mockito.ArgumentMatchers.eq(com.go.go.chat.enums.ChatAttachmentTargetType.CHANNEL_POST_COMMENT),
                        any(UUID.class),
                        org.mockito.ArgumentMatchers.eq(List.of(attachmentId))))
                .thenReturn(List.of(summary));
        when(attachmentService.findSummariesByTargets(
                        org.mockito.ArgumentMatchers.eq(com.go.go.chat.enums.ChatAttachmentTargetType.CHANNEL_POST_COMMENT),
                        org.mockito.ArgumentMatchers.anyCollection()))
                .thenAnswer(inv -> {
                    java.util.Collection<UUID> ids = inv.getArgument(1);
                    if (ids.isEmpty()) {
                        return java.util.Map.of();
                    }
                    return java.util.Map.of(ids.iterator().next(), List.of(summary));
                });

        var created = postService.createProjectPostComment(
                projectId,
                channelId,
                postId,
                authorId,
                new ChatChannelPostCommentCreateRequest(UUID.randomUUID(), "   ", null, List.of(attachmentId)));

        assertThat(created.comment().content()).isNull();
        assertThat(created.comment().attachments()).containsExactly(summary);

        assertThatThrownBy(() -> postService.createProjectPostComment(
                        projectId,
                        channelId,
                        postId,
                        authorId,
                        new ChatChannelPostCommentCreateRequest(
                                UUID.randomUUID(), "Two images", null, List.of(UUID.randomUUID(), UUID.randomUUID()))))
                .isInstanceOf(com.go.go.exception.AppException.class)
                .extracting(ex -> ((com.go.go.exception.AppException) ex).getErrorCode())
                .isEqualTo(ErrorCode.ATTACHMENT_SIZE_EXCEEDED);

        assertThatThrownBy(() -> postService.createProjectPostComment(
                        projectId,
                        channelId,
                        postId,
                        authorId,
                        new ChatChannelPostCommentCreateRequest(UUID.randomUUID(), "   ", null, List.of())))
                .isInstanceOf(com.go.go.exception.AppException.class)
                .extracting(ex -> ((com.go.go.exception.AppException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void deleteRootCommentWithActiveReplies_returnsMaskedPlaceholderAndMarksAttachmentDeleted() {
        UUID projectId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();
        UUID rootAuthorId = UUID.randomUUID();
        UUID childAuthorId = UUID.randomUUID();
        UUID rootId = UUID.randomUUID();
        UUID childId = UUID.randomUUID();
        UUID attachmentId = UUID.randomUUID();

        com.go.go.chat.entities.ChatRoomDocument channel = generalChannel(channelId, projectId, "General");
        com.go.go.chat.entities.ChatChannelPostDocument post = generalPost(postId, channelId, projectId, rootAuthorId);
        ChatRoomMemberDocument rootMember = activeMember(channelId, projectId, rootAuthorId, ChatRoomRole.MEMBER);

        com.go.go.chat.entities.ChatChannelPostCommentDocument rootDoc =
                commentDoc(rootId, postId, channelId, projectId, rootAuthorId, "Original root", null, null, null);
        rootDoc.setAttachmentIds(List.of(attachmentId));
        com.go.go.chat.entities.ChatChannelPostCommentDocument childDoc =
                commentDoc(childId, postId, channelId, projectId, childAuthorId, "Active child", rootId, rootId, rootAuthorId);

        when(accountQueryService.isAccountEnabled(rootAuthorId)).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, rootAuthorId))
                .thenReturn(Optional.of(new ProjectAccessService.ProjectAccessSnapshot(
                        projectId, rootAuthorId, com.go.go.project.enums.ProjectRole.MEMBER, false)));
        when(roomRepository.findByIdAndProjectIdAndRoomType(
                        channelId, projectId, com.go.go.chat.enums.ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(channel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(
                        channelId, rootAuthorId, com.go.go.chat.enums.ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(rootMember));
        when(postRepository.findByIdAndChannelId(postId, channelId)).thenReturn(Optional.of(post));
        when(commentRepository.findByIdAndPostIdAndChannelId(rootId, postId, channelId)).thenReturn(Optional.of(rootDoc));
        when(commentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(commentRepository.existsByPostIdAndParentCommentIdAndDeletedAtIsNull(postId, rootId)).thenReturn(true);
        when(commentRepository.findByPostIdOrderByCreatedAtAscIdAsc(postId)).thenReturn(List.of(rootDoc, childDoc));
        when(accountQueryService.findAccountSummariesByIds(any())).thenReturn(java.util.Map.of(
                rootAuthorId, new AccountQueryService.AccountSummary(rootAuthorId, "Root", "r@go.test", null, true),
                childAuthorId, new AccountQueryService.AccountSummary(childAuthorId, "Child", "c@go.test", null, true)));

        postService.deleteProjectPostComment(projectId, channelId, postId, rootId, rootAuthorId);

        verify(attachmentService)
                .markDeletedByTarget(com.go.go.chat.enums.ChatAttachmentTargetType.CHANNEL_POST_COMMENT, rootId);
        List<com.go.go.chat.dto.ChatChannelPostCommentResponse> listed =
                postService.listProjectPostComments(projectId, channelId, postId, rootAuthorId);
        assertThat(listed).hasSize(2);
        assertThat(listed.get(0).deleted()).isTrue();
        assertThat(listed.get(0).content()).isNull();
        assertThat(listed.get(0).attachments()).isEmpty();
        assertThat(listed.get(1).commentId()).isEqualTo(childId);

        // When root has no active replies left, deleting it hides it from listComments
        childDoc.setDeletedAt(Instant.now());
        List<com.go.go.chat.dto.ChatChannelPostCommentResponse> listedWithoutReplies =
                postService.listProjectPostComments(projectId, channelId, postId, rootAuthorId);
        assertThat(listedWithoutReplies).isEmpty();
    }

    @Test
    void updateImageComment_preservesAttachmentsAndAllowsEmptyCaption() {
        UUID projectId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID commentId = UUID.randomUUID();
        UUID attachmentId = UUID.randomUUID();

        com.go.go.chat.entities.ChatRoomDocument channel = generalChannel(channelId, projectId, "General");
        com.go.go.chat.entities.ChatChannelPostDocument post = generalPost(postId, channelId, projectId, authorId);
        ChatRoomMemberDocument member = activeMember(channelId, projectId, authorId, ChatRoomRole.MEMBER);
        com.go.go.chat.entities.ChatChannelPostCommentDocument comment =
                commentDoc(commentId, postId, channelId, projectId, authorId, "Caption", null, null, null);
        comment.setAttachmentIds(List.of(attachmentId));

        var summary = new com.go.go.chat.contract.ChatAttachmentSummaryResponse(
                attachmentId,
                "photo.png",
                "image/png",
                com.go.go.chat.enums.ChatAttachmentMediaKind.IMAGE,
                2048L);

        when(accountQueryService.isAccountEnabled(authorId)).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, authorId))
                .thenReturn(Optional.of(new ProjectAccessService.ProjectAccessSnapshot(
                        projectId, authorId, com.go.go.project.enums.ProjectRole.MEMBER, false)));
        when(roomRepository.findByIdAndProjectIdAndRoomType(
                        channelId, projectId, com.go.go.chat.enums.ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(channel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(
                        channelId, authorId, com.go.go.chat.enums.ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(member));
        when(postRepository.findByIdAndChannelId(postId, channelId)).thenReturn(Optional.of(post));
        when(commentRepository.findByIdAndPostIdAndChannelId(commentId, postId, channelId)).thenReturn(Optional.of(comment));
        when(commentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(attachmentService.findSummariesByTargets(
                        org.mockito.ArgumentMatchers.eq(com.go.go.chat.enums.ChatAttachmentTargetType.CHANNEL_POST_COMMENT),
                        org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(java.util.Map.of(commentId, List.of(summary)));
        when(accountQueryService.findAccountSummariesByIds(any())).thenReturn(java.util.Map.of(
                authorId, new AccountQueryService.AccountSummary(authorId, "Author", "a@go.test", null, true)));

        var updated = postService.updateProjectPostComment(
                projectId, channelId, postId, commentId, authorId, new ChatChannelPostCommentUpdateRequest("   "));

        assertThat(updated.content()).isNull();
        assertThat(updated.attachments()).containsExactly(summary);
    }

    private static com.go.go.chat.entities.ChatRoomDocument generalChannel(
            UUID channelId, UUID projectId, String name) {
        com.go.go.chat.entities.ChatRoomDocument room = new com.go.go.chat.entities.ChatRoomDocument();
        room.setId(channelId);
        room.setProjectId(projectId);
        room.setRoomType(com.go.go.chat.enums.ChatRoomType.CHANNEL);
        room.setStatus(com.go.go.chat.enums.ChatRoomStatus.ACTIVE);
        room.setName(name);
        room.setCreatedAt(Instant.now());
        return room;
    }

    private static com.go.go.chat.entities.ChatChannelPostDocument generalPost(
            UUID postId, UUID channelId, UUID projectId, UUID authorId) {
        com.go.go.chat.entities.ChatChannelPostDocument post = new com.go.go.chat.entities.ChatChannelPostDocument();
        post.setId(postId);
        post.setChannelId(channelId);
        post.setProjectId(projectId);
        post.setAuthorAccountId(authorId);
        post.setPostCategory(com.go.go.chat.contract.ChatPostCategory.GENERAL);
        post.setContent("Post content");
        post.setCreatedAt(Instant.now());
        return post;
    }

    private static com.go.go.chat.entities.ChatChannelPostCommentDocument commentDoc(
            UUID id,
            UUID postId,
            UUID channelId,
            UUID projectId,
            UUID authorId,
            String content,
            UUID parentCommentId,
            UUID replyToCommentId,
            UUID replyToAccountId) {
        com.go.go.chat.entities.ChatChannelPostCommentDocument doc =
                new com.go.go.chat.entities.ChatChannelPostCommentDocument();
        doc.setId(id);
        doc.setPostId(postId);
        doc.setChannelId(channelId);
        doc.setProjectId(projectId);
        doc.setAuthorAccountId(authorId);
        doc.setClientCommentId(UUID.randomUUID());
        doc.setContent(content);
        doc.setParentCommentId(parentCommentId);
        doc.setReplyToCommentId(replyToCommentId);
        doc.setReplyToAccountId(replyToAccountId);
        doc.setCreatedAt(Instant.now());
        return doc;
    }

    @Test
    void commentReactionCrud_updatesCountsMyReactionAndRejectsDeletedComment() {
        UUID projectId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        UUID postId = UUID.randomUUID();
        UUID authorId = UUID.randomUUID();
        UUID reactorId = UUID.randomUUID();
        UUID commentId = UUID.randomUUID();

        com.go.go.chat.entities.ChatRoomDocument channel = generalChannel(channelId, projectId, "General");
        com.go.go.chat.entities.ChatChannelPostDocument post = generalPost(postId, channelId, projectId, authorId);
        ChatRoomMemberDocument reactorMember = activeMember(channelId, projectId, reactorId, ChatRoomRole.MEMBER);
        com.go.go.chat.entities.ChatChannelPostCommentDocument comment =
                commentDoc(commentId, postId, channelId, projectId, authorId, "Nice post!", null, null, null);

        when(accountQueryService.isAccountEnabled(reactorId)).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, reactorId))
                .thenReturn(Optional.of(new ProjectAccessService.ProjectAccessSnapshot(
                        projectId, reactorId, com.go.go.project.enums.ProjectRole.MEMBER, false)));
        when(roomRepository.findByIdAndProjectIdAndRoomType(
                        channelId, projectId, com.go.go.chat.enums.ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(channel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(
                        channelId, reactorId, com.go.go.chat.enums.ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(reactorMember));
        when(postRepository.findByIdAndChannelId(postId, channelId)).thenReturn(Optional.of(post));
        when(commentRepository.findByIdAndPostIdAndChannelId(commentId, postId, channelId))
                .thenReturn(Optional.of(comment));
        when(commentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(commentRepository.findByPostIdOrderByCreatedAtAscIdAsc(postId)).thenReturn(List.of(comment));
        when(accountQueryService.findAccountSummariesByIds(any())).thenReturn(java.util.Map.of(
                authorId, new AccountQueryService.AccountSummary(authorId, "Author", "a@go.test", null, true)));

        var likeRes = postService.upsertProjectPostCommentReaction(
                projectId,
                channelId,
                postId,
                commentId,
                reactorId,
                new com.go.go.chat.dto.ChatChannelPostReactionRequest(
                        com.go.go.chat.enums.ChatPostReactionType.LIKE));
        assertThat(likeRes.myReaction()).isEqualTo(com.go.go.chat.enums.ChatPostReactionType.LIKE);
        assertThat(likeRes.reactionCounts()).containsEntry(com.go.go.chat.enums.ChatPostReactionType.LIKE, 1L);

        var heartRes = postService.upsertProjectPostCommentReaction(
                projectId,
                channelId,
                postId,
                commentId,
                reactorId,
                new com.go.go.chat.dto.ChatChannelPostReactionRequest(
                        com.go.go.chat.enums.ChatPostReactionType.HEART));
        assertThat(heartRes.myReaction()).isEqualTo(com.go.go.chat.enums.ChatPostReactionType.HEART);
        assertThat(heartRes.reactionCounts())
                .containsOnly(java.util.Map.entry(com.go.go.chat.enums.ChatPostReactionType.HEART, 1L));

        var listed = postService.listProjectPostComments(projectId, channelId, postId, reactorId);
        assertThat(listed).hasSize(1);
        assertThat(listed.getFirst().myReaction()).isEqualTo(com.go.go.chat.enums.ChatPostReactionType.HEART);
        assertThat(listed.getFirst().reactionCounts())
                .containsOnly(java.util.Map.entry(com.go.go.chat.enums.ChatPostReactionType.HEART, 1L));

        postService.removeProjectPostCommentReaction(projectId, channelId, postId, commentId, reactorId);
        assertThat(comment.getReactions()).isEmpty();
        verify(realtimePublisher, org.mockito.Mockito.times(3))
                .publishToRoom(
                        org.mockito.ArgumentMatchers.eq(channelId),
                        org.mockito.ArgumentMatchers.eq(projectId),
                        any());

        comment.setDeletedAt(Instant.now());
        assertThatThrownBy(() -> postService.upsertProjectPostCommentReaction(
                        projectId,
                        channelId,
                        postId,
                        commentId,
                        reactorId,
                        new com.go.go.chat.dto.ChatChannelPostReactionRequest(
                                com.go.go.chat.enums.ChatPostReactionType.LIKE)))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(ex -> ((BusinessConflictException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_CONFLICT);
    }

    private static ChatRoomMemberDocument activeMember(
            UUID roomId, UUID projectId, UUID accountId, ChatRoomRole role) {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setId(UUID.randomUUID());
        member.setRoomId(roomId);
        member.setProjectId(projectId);
        member.setAccountId(accountId);
        member.setRoomRole(role);
        member.setStatus(ChatMemberStatus.ACTIVE);
        member.setJoinedAt(Instant.now());
        return member;
    }
}
