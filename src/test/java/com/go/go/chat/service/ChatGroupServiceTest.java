package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatGroupProperties;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatAttachmentSummaryResponse;
import com.go.go.chat.contract.ChatRoomMetadataChangedEvent;
import com.go.go.chat.contract.ChatRoomSummaryResponse;
import com.go.go.chat.dto.ChatGroupAdminTransferRequest;
import com.go.go.chat.dto.ChatGroupCreateRequest;
import com.go.go.chat.dto.ChatGroupDetailResponse;
import com.go.go.chat.dto.ChatGroupJoinPreviewResponse;
import com.go.go.chat.dto.ChatGroupUpdateRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest.JoinDecision;
import com.go.go.chat.dto.ChatRoomAddMemberRequest;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatAttachmentMediaKind;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.enums.ChatSystemEventType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.service.ChatGroupService.GroupCreateResult;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.chat.websocket.ChatSessionRegistry;
import com.go.go.common.ErrorCode;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.exception.AppException;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.MembershipForbiddenException;
import com.go.go.exception.ResourceNotFoundException;
import com.go.go.project.enums.ProjectRole;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;

class ChatGroupServiceTest {

    private ChatRoomRepository roomRepository;
    private ChatRoomMemberRepository memberRepository;
    private ChatAccessPolicy chatAccessPolicy;
    private ProjectAccessService projectAccessService;
    private AccountQueryService accountQueryService;
    private ChatRealtimePublisher realtimePublisher;
    private ChatSessionRegistry sessionRegistry;
    private ChatMetrics chatMetrics;
    private ChatMessageService chatMessageService;
    private ChatGroupServiceImpl service;

    private final UUID projectId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private final UUID memberTwoId = UUID.randomUUID();
    private final UUID memberThreeId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        roomRepository = mock(ChatRoomRepository.class);
        memberRepository = mock(ChatRoomMemberRepository.class);
        chatAccessPolicy = mock(ChatAccessPolicy.class);
        projectAccessService = mock(ProjectAccessService.class);
        accountQueryService = mock(AccountQueryService.class);
        realtimePublisher = mock(ChatRealtimePublisher.class);
        sessionRegistry = mock(ChatSessionRegistry.class);
        chatMetrics = new ChatMetrics(new SimpleMeterRegistry());
        chatMessageService = mock(ChatMessageService.class);
        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<ChatMessageService> msgServiceProvider =
                mock(org.springframework.beans.factory.ObjectProvider.class);
        when(msgServiceProvider.getIfAvailable()).thenReturn(chatMessageService);
        service = new ChatGroupServiceImpl(
                roomRepository,
                memberRepository,
                chatAccessPolicy,
                projectAccessService,
                accountQueryService,
                realtimePublisher,
                sessionRegistry,
                chatMetrics,
                msgServiceProvider);
    }

    @Test
    void createGroupRequiresMin3ActiveMembers() {
        when(chatAccessPolicy.requireProjectWriteAccess(projectId, actorId)).thenReturn(ProjectRole.MEMBER);

        assertThatThrownBy(() -> service.createGroup(
                projectId,
                new ChatGroupCreateRequest("Two Only", null, List.of(memberTwoId), false),
                null,
                actorId))
                .isInstanceOf(AppException.class)
                .extracting(ex -> ((AppException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        verify(roomRepository, never()).save(any());
    }

    @Test
    void createGroupCreatesAdminAndMembersAndSupportsIdempotencyKeyReplay() {
        when(chatAccessPolicy.requireProjectWriteAccess(projectId, actorId)).thenReturn(ProjectRole.MEMBER);
        when(projectAccessService.findActiveMemberAccountIds(eq(projectId), any()))
                .thenReturn(Set.of(memberTwoId, memberThreeId));
        when(accountQueryService.findAccountSummariesByIds(any())).thenReturn(Map.of(
                actorId, new AccountSummary(actorId, "Luan", "luan@go.test", null, true),
                memberTwoId, new AccountSummary(memberTwoId, "Gia", "gia@go.test", null, true),
                memberThreeId, new AccountSummary(memberThreeId, "Khang", "khang@go.test", null, true)));

        GroupCreateResult created = service.createGroup(
                projectId,
                new ChatGroupCreateRequest(
                        "  Backend Group  ", "  Chat sync  ", List.of(memberTwoId, memberThreeId), false),
                "idem-key-1",
                actorId);

        ChatGroupDetailResponse detail = created.group();
        assertThat(created.created()).isTrue();
        assertThat(detail.name()).isEqualTo("Backend Group");
        assertThat(detail.defaultGroup()).isFalse();
        assertThat(detail.status()).isEqualTo(ChatRoomStatus.ACTIVE);
        assertThat(detail.members()).hasSize(3);
        assertThat(detail.members().getFirst().roomRole()).isEqualTo("ADMIN");

        verify(roomRepository).save(any(ChatRoomDocument.class));
        verify(memberRepository).saveAll(anyList());
        verify(realtimePublisher, org.mockito.Mockito.times(3))
                .publishToRoom(eq(detail.roomId()), eq(projectId), any(ChatEventPayload.class));
        verify(realtimePublisher, never()).publishToUser(eq(actorId), any(ChatEventPayload.class));
        verify(realtimePublisher).publishToUser(eq(memberTwoId), any(ChatEventPayload.class));
        verify(realtimePublisher).publishToUser(eq(memberThreeId), any(ChatEventPayload.class));

        // Replay with same Idempotency-Key returns created=false without saving a second room
        ChatRoomDocument existingRoom = groupRoom(detail.roomId(), projectId, "Backend Group", false, 0L);
        existingRoom.setIdempotencyKey("idem-key-1");
        ChatRoomMemberDocument selfDoc = memberDoc(
                detail.roomId(), projectId, actorId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE, 0L);
        when(roomRepository.findByCreatedByAndIdempotencyKey(actorId, "idem-key-1"))
                .thenReturn(Optional.of(existingRoom));
        when(memberRepository.findByRoomIdAndAccountId(detail.roomId(), actorId)).thenReturn(Optional.of(selfDoc));
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(detail.roomId(), ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(selfDoc));

        GroupCreateResult replay = service.createGroup(
                projectId,
                new ChatGroupCreateRequest("Backend Group", null, List.of(memberTwoId, memberThreeId), false),
                "idem-key-1",
                actorId);
        assertThat(replay.created()).isFalse();
        assertThat(replay.group().roomId()).isEqualTo(detail.roomId());
        verify(roomRepository, org.mockito.Mockito.times(1)).save(any());
    }

    @Test
    void createGlobalGroupUsesEnabledAccountsWithNullProjectId() {
        when(accountQueryService.findAccountSummariesByIds(any())).thenReturn(Map.of(
                actorId, new AccountSummary(actorId, "Luan", "luan@go.test", null, true),
                memberTwoId, new AccountSummary(memberTwoId, "Gia", "gia@go.test", null, true),
                memberThreeId, new AccountSummary(memberThreeId, "Khang", "khang@go.test", null, true)));

        GroupCreateResult res = service.createGroup(
                null,
                new ChatGroupCreateRequest("Global Trio", null, List.of(memberTwoId, memberThreeId), false),
                null,
                actorId);

        assertThat(res.created()).isTrue();
        assertThat(res.group().projectId()).isNull();
        assertThat(res.group().members()).hasSize(3);
        verify(chatAccessPolicy).requireEnabledCaller(actorId);
    }

    @Test
    void listMyGroupsFiltersToCallerActiveGroupsAndComputesPagination() {
        when(chatAccessPolicy.requireProjectReadAccess(projectId, actorId)).thenReturn(ProjectRole.MEMBER);

        UUID myGroupId = UUID.randomUUID();
        UUID unjoinedGroupId = UUID.randomUUID();

        ChatRoomMemberDocument membership = new ChatRoomMemberDocument();
        membership.setRoomId(myGroupId);
        membership.setProjectId(projectId);
        membership.setAccountId(actorId);
        membership.setLastReadSeq(3L);
        when(memberRepository.findByAccountIdAndStatusAndProjectId(actorId, ChatMemberStatus.ACTIVE, projectId))
                .thenReturn(List.of(membership));

        ChatRoomDocument myGroup = groupRoom(myGroupId, projectId, "My Group", false, 8L);
        ChatRoomDocument otherGroup = groupRoom(unjoinedGroupId, projectId, "Other Group", false, 2L);
        when(roomRepository.findByProjectIdAndRoomTypeAndArchivedAtIsNullOrderByUpdatedAtDesc(
                projectId, ChatRoomType.GROUP)).thenReturn(List.of(myGroup, otherGroup));

        ChatRoomPageResponse<ChatRoomSummaryResponse> page = service.listMyGroups(projectId, false, 0, 20, actorId);

        assertThat(page.items()).hasSize(1);
        assertThat(page.items().getFirst().roomId()).isEqualTo(myGroupId);
        assertThat(page.items().getFirst().unreadCount()).isEqualTo(5L);
    }

    @Test
    void firstTimeJoinAndRejoinBothKeepVisibleFromSeqNull() {
        UUID groupId = UUID.randomUUID();
        ChatRoomDocument room = groupRoom(groupId, projectId, "Approval Group", true, 12L);
        ChatRoomMemberDocument admin = memberDoc(groupId, projectId, actorId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE, 12L);
        when(chatAccessPolicy.requireCanSendMessage(groupId, actorId))
                .thenReturn(new AuthorizedRoomContext(room, admin, ProjectRole.MEMBER));
        when(projectAccessService.findActiveMemberAccountIds(projectId, List.of(memberTwoId)))
                .thenReturn(Set.of(memberTwoId));
        when(memberRepository.findByRoomIdAndAccountId(groupId, memberTwoId)).thenReturn(Optional.empty());
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(admin));
        when(accountQueryService.findEnabledAccount(memberTwoId))
                .thenReturn(Optional.of(new AccountSummary(memberTwoId, "Khang", "khang@go.test", null, true)));

        ChatRoomMemberResponse pending = service.addMember(
                projectId, groupId, new ChatRoomAddMemberRequest(memberTwoId), actorId);
        assertThat(pending.status()).isEqualTo("PENDING_APPROVAL");
        verify(realtimePublisher).publishToUser(eq(actorId), any(ChatEventPayload.class));

        // First-time approval: visibleFromSeq stays null
        ChatRoomMemberDocument pendingDoc = memberDoc(
                groupId, projectId, memberTwoId, ChatRoomRole.MEMBER, ChatMemberStatus.PENDING_APPROVAL, 12L);
        pendingDoc.setId(pending.id());
        pendingDoc.setVisibleFromSeq(null);
        when(chatAccessPolicy.requireGroupAdmin(projectId, groupId, actorId, true))
                .thenReturn(new AuthorizedRoomContext(room, admin, ProjectRole.MEMBER));
        when(memberRepository.findById(pending.id())).thenReturn(Optional.of(pendingDoc));

        ChatRoomMemberResponse approvedFirstTime = service.handleJoinRequest(
                projectId, groupId, pending.id(), new ChatJoinRequestDecisionRequest(JoinDecision.APPROVE), actorId);
        assertThat(approvedFirstTime.status()).isEqualTo("ACTIVE");
        assertThat(pendingDoc.getVisibleFromSeq()).isNull();

        // Direct re-add of a previously REMOVED member (requireApproval=false) also retains full history (null)
        room.setRequireApproval(false);
        room.setLastSeq(25L);
        ChatRoomMemberDocument removedDoc = memberDoc(
                groupId, projectId, memberThreeId, ChatRoomRole.MEMBER, ChatMemberStatus.REMOVED, 5L);
        removedDoc.setVisibleFromSeq(5L);
        when(projectAccessService.findActiveMemberAccountIds(projectId, List.of(memberThreeId)))
                .thenReturn(Set.of(memberThreeId));
        when(memberRepository.findByRoomIdAndAccountId(groupId, memberThreeId)).thenReturn(Optional.of(removedDoc));
        when(accountQueryService.findEnabledAccount(memberThreeId))
                .thenReturn(Optional.of(new AccountSummary(memberThreeId, "Gia", "gia@go.test", null, true)));

        service.addMember(projectId, groupId, new ChatRoomAddMemberRequest(memberThreeId), actorId);
        assertThat(removedDoc.getStatus()).isEqualTo(ChatMemberStatus.ACTIVE);
        assertThat(removedDoc.getVisibleFromSeq()).isNull();
    }

    @Test
    void defaultGroupForbidsManualRemoveAndLeave() {
        UUID groupId = UUID.randomUUID();
        ChatRoomDocument defaultGroup = groupRoom(groupId, projectId, "Project Group", false, 0L);
        defaultGroup.setDefault(true);
        ChatRoomMemberDocument admin = memberDoc(groupId, projectId, actorId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE, 0L);

        when(chatAccessPolicy.requireGroupAdmin(projectId, groupId, actorId, true))
                .thenReturn(new AuthorizedRoomContext(defaultGroup, admin, ProjectRole.OWNER));
        when(chatAccessPolicy.requireCanLeaveGroup(projectId, groupId, actorId))
                .thenReturn(new AuthorizedRoomContext(defaultGroup, admin, ProjectRole.OWNER));

        assertThatThrownBy(() -> service.removeMember(projectId, groupId, memberTwoId, actorId))
                .isInstanceOf(MembershipForbiddenException.class);
        assertThatThrownBy(() -> service.leaveGroup(projectId, groupId, actorId))
                .isInstanceOf(MembershipForbiddenException.class);
    }

    @Test
    void regularGroupRejectsRemoveAndLeaveBelow3MembersAndGuardsSoleAdmin() {
        UUID groupId = UUID.randomUUID();
        ChatRoomDocument room = groupRoom(groupId, projectId, "Squad", false, 5L);
        ChatRoomMemberDocument admin = memberDoc(groupId, projectId, actorId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE, 5L);
        ChatRoomMemberDocument target = memberDoc(groupId, projectId, memberTwoId, ChatRoomRole.MEMBER, ChatMemberStatus.ACTIVE, 5L);

        // With 4 members (remaining = 3 >= 3), sole admin leaving must transfer admin first (400)
        when(chatAccessPolicy.requireCanLeaveGroup(projectId, groupId, actorId))
                .thenReturn(new AuthorizedRoomContext(room, admin, ProjectRole.MEMBER));
        when(memberRepository.countByRoomIdAndStatus(groupId, ChatMemberStatus.ACTIVE)).thenReturn(4L);
        when(memberRepository.countByRoomIdAndStatusAndRoomRole(
                groupId, ChatMemberStatus.ACTIVE, ChatRoomRole.ADMIN)).thenReturn(1L);

        assertThatThrownBy(() -> service.leaveGroup(projectId, groupId, actorId))
                .isInstanceOf(AppException.class)
                .extracting(ex -> ((AppException) ex).getErrorCode())
                .isEqualTo(ErrorCode.ADMIN_TRANSFER_REQUIRED);

        // With 3 members (remaining = 2 < 3) -> both removeMember and leaveGroup must fail with 409 RESOURCE_CONFLICT
        when(chatAccessPolicy.requireGroupAdmin(projectId, groupId, actorId, true))
                .thenReturn(new AuthorizedRoomContext(room, admin, ProjectRole.MEMBER));
        when(memberRepository.findByRoomIdAndAccountId(groupId, memberTwoId)).thenReturn(Optional.of(target));
        when(memberRepository.countByRoomIdAndStatus(groupId, ChatMemberStatus.ACTIVE)).thenReturn(3L);

        assertThatThrownBy(() -> service.removeMember(projectId, groupId, memberTwoId, actorId))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(ex -> ((BusinessConflictException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_CONFLICT);

        assertThatThrownBy(() -> service.leaveGroup(projectId, groupId, actorId))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(ex -> ((BusinessConflictException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_CONFLICT);

        assertThat(room.isArchived()).isFalse();
        verify(sessionRegistry, never()).revokeRoomAccess(any(), any(), any(), any());
    }

    @Test
    void archiveGroupTransitionsRegularGroupToArchivedAndRejectsDefaultGroup() {
        UUID groupId = UUID.randomUUID();
        ChatRoomDocument room = groupRoom(groupId, projectId, "Squad", false, 5L);
        ChatRoomMemberDocument admin = memberDoc(groupId, projectId, actorId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE, 5L);

        when(chatAccessPolicy.requireGroupAdmin(projectId, groupId, actorId, false))
                .thenReturn(new AuthorizedRoomContext(room, admin, ProjectRole.MEMBER));
        when(chatAccessPolicy.requireProjectWriteAccess(projectId, actorId)).thenReturn(ProjectRole.MEMBER);
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(admin));
        when(accountQueryService.findAccountSummariesByIds(any())).thenReturn(Map.of(
                actorId, new AccountSummary(actorId, "Luan", "luan@go.test", null, true)));

        ChatGroupDetailResponse archived = service.archiveGroup(projectId, groupId, actorId);
        assertThat(archived.status()).isEqualTo(ChatRoomStatus.ARCHIVED);
        assertThat(room.isArchived()).isTrue();
        verify(roomRepository).save(room);

        ChatRoomDocument defaultRoom = groupRoom(UUID.randomUUID(), projectId, "Default", false, 0L);
        defaultRoom.setDefault(true);
        when(chatAccessPolicy.requireGroupAdmin(projectId, defaultRoom.getId(), actorId, false))
                .thenReturn(new AuthorizedRoomContext(defaultRoom, admin, ProjectRole.OWNER));

        assertThatThrownBy(() -> service.archiveGroup(projectId, defaultRoom.getId(), actorId))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(ex -> ((BusinessConflictException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_CONFLICT);
    }

    @Test
    void transferAdminUpdatesRolesAndPublishesEvent() {
        UUID groupId = UUID.randomUUID();
        ChatRoomDocument room = groupRoom(groupId, projectId, "Squad", false, 5L);
        ChatRoomMemberDocument admin = memberDoc(groupId, projectId, actorId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE, 5L);
        ChatRoomMemberDocument nextAdmin = memberDoc(groupId, projectId, memberTwoId, ChatRoomRole.MEMBER, ChatMemberStatus.ACTIVE, 5L);

        when(chatAccessPolicy.requireGroupAdmin(projectId, groupId, actorId, true))
                .thenReturn(new AuthorizedRoomContext(room, admin, ProjectRole.MEMBER));
        when(memberRepository.findByRoomIdAndAccountId(groupId, memberTwoId)).thenReturn(Optional.of(nextAdmin));
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(admin, nextAdmin));

        service.transferAdmin(projectId, groupId, new ChatGroupAdminTransferRequest(memberTwoId), actorId);
        assertThat(nextAdmin.getRoomRole()).isEqualTo(ChatRoomRole.ADMIN);
        assertThat(admin.getRoomRole()).isEqualTo(ChatRoomRole.MEMBER);

        ArgumentCaptor<ChatEventPayload> captor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToRoom(eq(groupId), eq(projectId), captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo(ChatEventType.GROUP_ADMIN_TRANSFERRED);
    }

    @Test
    void nonGroupRoomReturns404ResourceNotFound() {
        UUID channelId = UUID.randomUUID();
        ChatRoomDocument channelRoom = new ChatRoomDocument();
        channelRoom.setId(channelId);
        channelRoom.setProjectId(projectId);
        channelRoom.setRoomType(ChatRoomType.CHANNEL);
        ChatRoomMemberDocument member = memberDoc(channelId, projectId, actorId, ChatRoomRole.MEMBER, ChatMemberStatus.ACTIVE, 0L);

        when(chatAccessPolicy.requireRoomReadAccess(channelId, actorId))
                .thenReturn(new AuthorizedRoomContext(channelRoom, member, ProjectRole.MEMBER));

        assertThatThrownBy(() -> service.getGroupDetail(projectId, channelId, actorId))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void addMemberRejectsDuplicateActiveMemberWithConflict409() {
        UUID groupId = UUID.randomUUID();
        ChatRoomDocument room = groupRoom(groupId, projectId, "Group", false, 0L);
        ChatRoomMemberDocument caller = memberDoc(groupId, projectId, actorId, ChatRoomRole.MEMBER, ChatMemberStatus.ACTIVE, 0L);
        ChatRoomMemberDocument existing = memberDoc(groupId, projectId, memberTwoId, ChatRoomRole.MEMBER, ChatMemberStatus.ACTIVE, 0L);

        when(chatAccessPolicy.requireCanSendMessage(groupId, actorId))
                .thenReturn(new AuthorizedRoomContext(room, caller, ProjectRole.MEMBER));
        when(projectAccessService.findActiveMemberAccountIds(projectId, List.of(memberTwoId)))
                .thenReturn(Set.of(memberTwoId));
        when(memberRepository.findByRoomIdAndAccountId(groupId, memberTwoId)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.addMember(
                projectId, groupId, new ChatRoomAddMemberRequest(memberTwoId), actorId))
                .isInstanceOf(BusinessConflictException.class)
                .extracting(ex -> ((BusinessConflictException) ex).getErrorCode())
                .isEqualTo(ErrorCode.MEMBERSHIP_ALREADY_EXISTS);
    }

    @Test
    void joinPreviewAndSelfJoinRespectApprovalAndRejoinHistoryBoundary() {
        UUID groupId = UUID.randomUUID();
        ChatRoomDocument room = groupRoom(groupId, null, "Share Link Group", true, 12L);
        ChatRoomMemberDocument adminMember = memberDoc(
                groupId, null, memberTwoId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE, 12L);

        when(roomRepository.findByIdAndProjectIdIsNullAndRoomType(groupId, ChatRoomType.GROUP))
                .thenReturn(Optional.of(room));
        when(memberRepository.countByRoomIdAndStatus(groupId, ChatMemberStatus.ACTIVE)).thenReturn(3L);
        when(memberRepository.findByRoomIdAndAccountId(groupId, actorId)).thenReturn(Optional.empty());

        ChatGroupJoinPreviewResponse preview = service.getJoinPreview(null, groupId, actorId);
        assertThat(preview.membershipStatus()).isEqualTo("NONE");
        assertThat(preview.requireApproval()).isTrue();
        assertThat(preview.memberCount()).isEqualTo(3);

        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(adminMember));
        when(accountQueryService.findEnabledAccount(actorId))
                .thenReturn(Optional.of(new AccountSummary(actorId, "Luan", "luan@go.local", null, true)));

        ChatRoomMemberResponse pendingRes = service.joinGroupByLink(null, groupId, actorId);
        assertThat(pendingRes.status()).isEqualTo("PENDING_APPROVAL");
        verify(realtimePublisher).publishToUser(eq(memberTwoId), any(ChatEventPayload.class));

        // Now test requireApproval=false + rejoin -> ACTIVE directly and full history visible (visibleFromSeq = null)
        room.setRequireApproval(false);
        room.setLastSeq(30L);
        ChatRoomMemberDocument removedSelf = memberDoc(
                groupId, null, actorId, ChatRoomRole.MEMBER, ChatMemberStatus.REMOVED, 5L);
        removedSelf.setVisibleFromSeq(5L);
        when(memberRepository.findByRoomIdAndAccountId(groupId, actorId)).thenReturn(Optional.of(removedSelf));

        ChatRoomMemberResponse activeRes = service.joinGroupByLink(null, groupId, actorId);
        assertThat(activeRes.status()).isEqualTo("ACTIVE");
        assertThat(removedSelf.getVisibleFromSeq()).isNull();
        ArgumentCaptor<ChatEventPayload> joinedUserEvent = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToUser(eq(actorId), joinedUserEvent.capture());
        assertThat(joinedUserEvent.getValue().eventType()).isEqualTo(ChatEventType.MEMBER_ADDED);
        assertThat(joinedUserEvent.getValue().roomId()).isEqualTo(groupId);
        verify(chatMessageService).recordSystemEvent(
                eq(groupId), eq(null), eq(actorId), eq(ChatSystemEventType.MEMBER_JOINED_BY_LINK), eq(actorId), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void updateGroup_adminUpdatesAvatarAndProfile_emitsGroupUpdatedInvalidatesCacheAndEnforcesDefaultPolicy() {
        ChatAttachmentService attachmentService = mock(ChatAttachmentService.class);
        ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
        ChatGroupProperties groupProperties = new ChatGroupProperties();
        groupProperties.setAllowDefaultGroupProfileEdit(false);

        ObjectProvider<ChatMessageService> msgProvider = mock(ObjectProvider.class);
        ObjectProvider<ChatAttachmentService> attachmentProvider = mock(ObjectProvider.class);
        ObjectProvider<ChatGroupProperties> propsProvider = mock(ObjectProvider.class);
        when(msgProvider.getIfAvailable()).thenReturn(chatMessageService);
        when(attachmentProvider.getIfAvailable()).thenReturn(attachmentService);
        when(propsProvider.getIfAvailable()).thenReturn(groupProperties);

        ChatGroupServiceImpl configuredService = new ChatGroupServiceImpl(
                roomRepository,
                memberRepository,
                chatAccessPolicy,
                projectAccessService,
                accountQueryService,
                realtimePublisher,
                sessionRegistry,
                chatMetrics,
                msgProvider,
                eventPublisher,
                attachmentProvider,
                propsProvider);

        UUID groupId = UUID.randomUUID();
        UUID avatarAttachmentId = UUID.randomUUID();
        ChatRoomDocument room = groupRoom(groupId, projectId, "Old Group", false, 9L);
        ChatRoomMemberDocument admin = memberDoc(
                groupId, projectId, actorId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE, 9L);
        when(chatAccessPolicy.requireGroupAdmin(projectId, groupId, actorId, true))
                .thenReturn(new AuthorizedRoomContext(room, admin, ProjectRole.OWNER));
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(admin));
        when(accountQueryService.findAccountSummariesByIds(any())).thenReturn(Map.of(
                actorId, new AccountSummary(actorId, "Luan", "luan@go.test", null, true)));
        when(attachmentService.attachGroupAvatar(groupId, actorId, avatarAttachmentId))
                .thenReturn(new ChatAttachmentSummaryResponse(
                        avatarAttachmentId, "avatar.webp", "image/webp", ChatAttachmentMediaKind.IMAGE, 2048L));
        when(attachmentService.resolveAttachmentDownloadUrls(List.of(avatarAttachmentId)))
                .thenReturn(Map.of(avatarAttachmentId, "https://cdn.example/group-avatar.webp"));

        ChatGroupDetailResponse updated = configuredService.updateGroup(
                projectId,
                groupId,
                new ChatGroupUpdateRequest("  New Group Name  ", "  Squad chat  ", true, avatarAttachmentId, false),
                actorId);

        assertThat(updated.name()).isEqualTo("New Group Name");
        assertThat(updated.description()).isEqualTo("Squad chat");
        assertThat(updated.avatarAttachmentId()).isEqualTo(avatarAttachmentId);
        assertThat(updated.avatarUrl()).isEqualTo("https://cdn.example/group-avatar.webp");
        verify(eventPublisher).publishEvent(new ChatRoomMetadataChangedEvent(groupId));

        ArgumentCaptor<ChatEventPayload> wsCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToRoom(eq(groupId), eq(projectId), wsCaptor.capture());
        assertThat(wsCaptor.getValue().eventType()).isEqualTo(ChatEventType.GROUP_UPDATED);

        // Removing avatar transitions old target to DELETED cleanly
        configuredService.updateGroup(
                projectId,
                groupId,
                new ChatGroupUpdateRequest(null, null, null, null, true),
                actorId);
        verify(attachmentService).markDeletedByTarget(ChatAttachmentTargetType.GROUP_AVATAR, groupId);
        assertThat(room.getAvatarAttachmentId()).isNull();

        // Configured Default Group policy blocks profile edits when allowDefaultGroupProfileEdit = false
        UUID defaultGroupId = UUID.randomUUID();
        ChatRoomDocument defaultRoom = groupRoom(defaultGroupId, projectId, "Project Group", false, 1L);
        defaultRoom.setDefault(true);
        ChatRoomMemberDocument defaultAdmin = memberDoc(
                defaultGroupId, projectId, actorId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE, 1L);
        when(chatAccessPolicy.requireGroupAdmin(projectId, defaultGroupId, actorId, true))
                .thenReturn(new AuthorizedRoomContext(defaultRoom, defaultAdmin, ProjectRole.OWNER));

        assertThatThrownBy(() -> configuredService.updateGroup(
                projectId,
                defaultGroupId,
                new ChatGroupUpdateRequest("Rename Default", null, null, null, null),
                actorId))
                .isInstanceOf(MembershipForbiddenException.class);
    }

    private ChatRoomDocument groupRoom(
            UUID roomId, UUID targetProjectId, String name, boolean requireApproval, long lastSeq) {
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setRoomType(ChatRoomType.GROUP);
        room.setProjectId(targetProjectId);
        room.setDefault(false);
        room.setStatus(ChatRoomStatus.ACTIVE);
        room.setName(name);
        room.setRequireApproval(requireApproval);
        room.setLastSeq(lastSeq);
        room.setCreatedBy(actorId);
        room.setCreatedAt(Instant.now());
        room.setUpdatedAt(Instant.now());
        return room;
    }

    private ChatRoomMemberDocument memberDoc(
            UUID roomId, UUID targetProjectId, UUID accountId, ChatRoomRole role, ChatMemberStatus status, long lastReadSeq) {
        ChatRoomMemberDocument doc = new ChatRoomMemberDocument();
        doc.setId(UUID.randomUUID());
        doc.setRoomId(roomId);
        doc.setProjectId(targetProjectId);
        doc.setAccountId(accountId);
        doc.setRoomRole(role);
        doc.setStatus(status);
        doc.setLastReadSeq(lastReadSeq);
        doc.setJoinedAt(Instant.now());
        return doc;
    }
}
