package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.dto.ChatChannelCreateRequest;
import com.go.go.chat.dto.ChatChannelDetailResponse;
import com.go.go.chat.dto.ChatChannelUpdateRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest.JoinDecision;
import com.go.go.chat.dto.ChatJoinRequestResponse;
import com.go.go.chat.dto.ChatRoomAddMemberRequest;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.listener.ChatProjectChannelEventListener;
import com.go.go.chat.policy.ChannelAccessPolicy;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.service.ChatChannelService;
import com.go.go.chat.service.ChatChannelService.ChannelCreateResult;
import com.go.go.chat.service.ChatChannelServiceImpl;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.chat.websocket.ChatSessionRegistry;
import com.go.go.common.ErrorCode;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.common.authorization.ProjectAccessService.ProjectAccessSnapshot;
import com.go.go.exception.AppException;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.ResourceNotFoundException;
import com.go.go.project.contract.ProjectCreatedEvent;
import com.go.go.project.contract.ProjectMemberAddedEvent;
import com.go.go.project.contract.ProjectMembershipRevokedEvent;
import com.go.go.project.enums.ProjectRole;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class ChatChannelServiceTest {

    private AccountQueryService accountQueryService;
    private ProjectAccessService projectAccessService;
    private ChatRoomRepository roomRepository;
    private ChatRoomMemberRepository memberRepository;
    private ChatRealtimePublisher realtimePublisher;
    private ChatSessionRegistry sessionRegistry;
    private ChatMetrics chatMetrics;
    private ChannelAccessPolicy accessPolicy;
    private ChatChannelServiceImpl channelService;

    private final UUID projectId = UUID.randomUUID();
    private final UUID ownerId = UUID.randomUUID();
    private final UUID memberId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        accountQueryService = mock(AccountQueryService.class);
        projectAccessService = mock(ProjectAccessService.class);
        roomRepository = mock(ChatRoomRepository.class);
        memberRepository = mock(ChatRoomMemberRepository.class);
        realtimePublisher = mock(ChatRealtimePublisher.class);
        sessionRegistry = mock(ChatSessionRegistry.class);
        chatMetrics = mock(ChatMetrics.class);

        accessPolicy = new ChannelAccessPolicy(
                accountQueryService, projectAccessService, roomRepository, memberRepository);
        channelService = new ChatChannelServiceImpl(
                accessPolicy,
                accountQueryService,
                projectAccessService,
                roomRepository,
                memberRepository,
                realtimePublisher,
                sessionRegistry,
                chatMetrics);

        when(accountQueryService.isAccountEnabled(ownerId)).thenReturn(true);
        when(accountQueryService.isAccountEnabled(memberId)).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, ownerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, ownerId, ProjectRole.OWNER, false)));
    }

    @Test
    void validatesNameDescriptionAndPaginationConstraints() {
        assertThatThrownBy(() -> channelService.createProjectChannel(
                        projectId, ownerId, null, new ChatChannelCreateRequest("   ", null, null)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> channelService.createProjectChannel(
                        projectId, ownerId, null, new ChatChannelCreateRequest("bad\u0000name", null, null)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        String tooLongName = "a".repeat(121);
        assertThatThrownBy(() -> channelService.createProjectChannel(
                        projectId, ownerId, null, new ChatChannelCreateRequest(tooLongName, null, null)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        String tooLongDesc = "b".repeat(501);
        assertThatThrownBy(() -> channelService.createProjectChannel(
                        projectId, ownerId, null, new ChatChannelCreateRequest("valid", tooLongDesc, null)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> channelService.listProjectChannels(projectId, ownerId, false, -1, 20))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> channelService.listProjectChannels(projectId, ownerId, false, 0, 51))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void countsUnicodeCodePointsForEmojisAndHandlesIdempotentCreate() {
        String emojiName = "\uD83D\uDE80".repeat(120); // 120 Unicode code points, 240 UTF-16 chars
        UUID existingId = UUID.randomUUID();
        ChatRoomDocument existingRoom = newChannel(existingId, projectId, false, "existing");
        when(roomRepository.findByCreatedByAndIdempotencyKey(ownerId, "idem-1"))
                .thenReturn(Optional.of(existingRoom));
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(existingId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of());

        ChannelCreateResult retry = channelService.createProjectChannel(
                projectId, ownerId, "  idem-1  ", new ChatChannelCreateRequest(emojiName, "   ", null));
        assertThat(retry.created()).isFalse();
        assertThat(retry.channel().roomId()).isEqualTo(existingId);

        // Mismatched scope for the same Idempotency-Key fails with 409 RESOURCE_CONFLICT
        ChatRoomDocument wrongScopeRoom = newChannel(UUID.randomUUID(), null, false, "global");
        when(roomRepository.findByCreatedByAndIdempotencyKey(ownerId, "idem-wrong"))
                .thenReturn(Optional.of(wrongScopeRoom));
        assertThatThrownBy(() -> channelService.createProjectChannel(
                        projectId, ownerId, "idem-wrong", new ChatChannelCreateRequest("valid", null, null)))
                .isInstanceOf(BusinessConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RESOURCE_CONFLICT);
    }

    @Test
    void enforcesPermissionsAndGuardsForProjectAndGlobalChannels() {
        // Non-enabled caller -> 401
        UUID disabledCaller = UUID.randomUUID();
        when(accountQueryService.isAccountEnabled(disabledCaller)).thenReturn(false);
        assertThatThrownBy(() -> channelService.createGlobalChannel(
                        disabledCaller, null, new ChatChannelCreateRequest("Global", null, null)))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        // Non-owner cannot create Project Channel -> 403
        when(projectAccessService.findProjectAccessSnapshot(projectId, memberId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, memberId, ProjectRole.MEMBER, false)));
        assertThatThrownBy(() -> channelService.createProjectChannel(
                        projectId, memberId, null, new ChatChannelCreateRequest("Announcements", null, null)))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // VIEWER cannot add member even if active in channel -> 403
        UUID viewerId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        ChatRoomDocument projectChannel = newChannel(channelId, projectId, false, "Backend");
        ChatRoomMemberDocument viewerMember = newMember(channelId, projectId, viewerId, ChatRoomRole.MEMBER);
        when(accountQueryService.isAccountEnabled(viewerId)).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, viewerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, viewerId, ProjectRole.VIEWER, false)));
        when(roomRepository.findByIdAndProjectIdAndRoomType(channelId, projectId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(projectChannel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, viewerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(viewerMember));
        assertThatThrownBy(() -> channelService.addProjectChannelMember(
                        projectId, channelId, viewerId, new ChatRoomAddMemberRequest(ownerId)))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // Default channel cannot be archived -> 409 RESOURCE_CONFLICT
        UUID defaultId = UUID.randomUUID();
        ChatRoomDocument defaultChannel = newChannel(defaultId, projectId, true, "General");
        ChatRoomMemberDocument ownerMember = newMember(defaultId, projectId, ownerId, ChatRoomRole.ADMIN);
        when(roomRepository.findByIdAndProjectIdAndRoomType(defaultId, projectId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(defaultChannel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(defaultId, ownerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(ownerMember));
        assertThatThrownBy(() -> channelService.archiveProjectChannel(projectId, defaultId, ownerId))
                .isInstanceOf(BusinessConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RESOURCE_CONFLICT);

        // Active project member cannot be removed manually from Default Channel -> 400 VALIDATION_FAILED
        ChatRoomMemberDocument targetActiveMember = newMember(defaultId, projectId, memberId, ChatRoomRole.MEMBER);
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(defaultId, memberId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(targetActiveMember));
        when(projectAccessService.findActiveMemberAccountIds(projectId, List.of(memberId)))
                .thenReturn(Set.of(memberId));
        assertThatThrownBy(() -> channelService.removeProjectChannelMember(projectId, defaultId, ownerId, memberId))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        // Global channel sole ADMIN cannot be removed -> 400 VALIDATION_FAILED
        UUID globalId = UUID.randomUUID();
        ChatRoomDocument globalChannel = newChannel(globalId, null, false, "Community");
        ChatRoomMemberDocument globalAdmin = newMember(globalId, null, ownerId, ChatRoomRole.ADMIN);
        when(roomRepository.findByIdAndProjectIdIsNullAndRoomType(globalId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(globalChannel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(globalId, ownerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(globalAdmin));
        when(memberRepository.countByRoomIdAndStatusAndRoomRole(globalId, ChatMemberStatus.ACTIVE, ChatRoomRole.ADMIN))
                .thenReturn(1L);
        assertThatThrownBy(() -> channelService.removeGlobalChannelMember(globalId, ownerId, ownerId))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void handlesArchiveIdempotencyAndIsolatesWebSocketAndListenerFailures() {
        UUID channelId = UUID.randomUUID();
        ChatRoomDocument channel = newChannel(channelId, projectId, false, "Ops");
        ChatRoomMemberDocument ownerMember = newMember(channelId, projectId, ownerId, ChatRoomRole.ADMIN);
        when(roomRepository.findByIdAndProjectIdAndRoomType(channelId, projectId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(channel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, ownerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(ownerMember));
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(channelId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(ownerMember));
        when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(ownerId, new AccountSummary(ownerId, "Owner", "o@go.test", null, true)));
        when(projectAccessService.findActiveMemberRoles(eq(projectId), any()))
                .thenReturn(Map.of(ownerId, ProjectRole.OWNER));
        when(roomRepository.save(any(ChatRoomDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new IllegalStateException("broker down")).when(realtimePublisher).publishToRoom(any(), any(), any());

        ChatChannelDetailResponse archived = channelService.archiveProjectChannel(projectId, channelId, ownerId);
        assertThat(archived.archivedAt()).isNotNull();
        verify(chatMetrics).incrementWsBroadcastError(ChatEventType.CHANNEL_ARCHIVED.name());

        // Calling archive again returns 200 OK idempotently without saving/publishing a second time
        ChatChannelDetailResponse archivedAgain = channelService.archiveProjectChannel(projectId, channelId, ownerId);
        assertThat(archivedAgain.archivedAt()).isEqualTo(archived.archivedAt());

        // Event listener isolates runtime errors into metrics instead of propagating
        ChatChannelService failingService = mock(ChatChannelService.class);
        doThrow(new DuplicateKeyException("dup")).when(failingService).ensureDefaultProjectChannel(any(), any());
        doThrow(new IllegalStateException("mongo offline"))
                .when(failingService)
                .syncMemberToDefaultProjectChannel(any(), any(), any());
        doThrow(new IllegalStateException("mongo offline"))
                .when(failingService)
                .revokeMemberFromProjectChannels(any(), any(), any());

        ChatProjectChannelEventListener listener = new ChatProjectChannelEventListener(failingService, chatMetrics);
        listener.onProjectCreated(new ProjectCreatedEvent(projectId, ownerId, "Demo", Instant.now()));
        listener.onProjectMemberAdded(new ProjectMemberAddedEvent(projectId, memberId, ownerId, Instant.now()));
        listener.onProjectMembershipRevoked(
                new ProjectMembershipRevokedEvent(projectId, memberId, ownerId, Instant.now()));

        verify(chatMetrics).incrementDbWriteError("default_channel_create");
        verify(chatMetrics).incrementDbWriteError("default_channel_member_sync");
        verify(chatMetrics).incrementDbWriteError("channel_project_membership_revoked");
        verifyNoInteractions(sessionRegistry);

        // Revoke project membership cleans up CHANNEL rooms only and revokes WebSocket room access
        UUID groupId = UUID.randomUUID();
        ChatRoomDocument groupRoom = newChannel(groupId, projectId, false, "Project Group");
        groupRoom.setRoomType(ChatRoomType.GROUP);
        ChatRoomMemberDocument channelMembership = newMember(channelId, projectId, memberId, ChatRoomRole.MEMBER);
        ChatRoomMemberDocument groupMembership = newMember(groupId, projectId, memberId, ChatRoomRole.MEMBER);
        when(memberRepository.findByAccountIdAndStatusInAndProjectId(
                        memberId, List.of(ChatMemberStatus.ACTIVE, ChatMemberStatus.PENDING_APPROVAL), projectId))
                .thenReturn(List.of(channelMembership, groupMembership));
        when(roomRepository.findAllById(Set.of(channelId, groupId)))
                .thenReturn(List.of(channel, groupRoom));
        when(memberRepository.save(any(ChatRoomMemberDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        channelService.revokeMemberFromProjectChannels(projectId, memberId, ownerId);
        assertThat(channelMembership.getStatus()).isEqualTo(ChatMemberStatus.REMOVED);
        assertThat(groupMembership.getStatus()).isEqualTo(ChatMemberStatus.ACTIVE);
        verify(sessionRegistry).revokeRoomAccess(memberId, channelId, projectId, "PROJECT_MEMBERSHIP_REVOKED");

        // Verify disabled target rejection in global channel add member
        UUID globalId = UUID.randomUUID();
        ChatRoomDocument globalChannel = newChannel(globalId, null, false, "General");
        ChatRoomMemberDocument globalCaller = newMember(globalId, null, ownerId, ChatRoomRole.MEMBER);
        UUID disabledTarget = UUID.randomUUID();
        when(roomRepository.findByIdAndProjectIdIsNullAndRoomType(globalId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(globalChannel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(globalId, ownerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(globalCaller));
        when(accountQueryService.findEnabledAccount(disabledTarget)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> channelService.addGlobalChannelMember(
                        globalId, ownerId, new ChatRoomAddMemberRequest(disabledTarget)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void requireApproval_projectMemberNeedsApproval_whileOwnerAndAdminBypassAndCanApprove() {
        UUID projectId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID targetByMemberId = UUID.randomUUID();
        UUID targetByAdminId = UUID.randomUUID();

        ChatRoomDocument channel = newChannel(channelId, projectId, false, "Announcements");
        channel.setRequireApproval(true);

        ChatRoomMemberDocument ownerMembership = newMember(channelId, projectId, ownerId, ChatRoomRole.ADMIN);
        ChatRoomMemberDocument adminMembership = newMember(channelId, projectId, adminId, ChatRoomRole.MEMBER);
        ChatRoomMemberDocument memberMembership = newMember(channelId, projectId, memberId, ChatRoomRole.MEMBER);

        when(accountQueryService.isAccountEnabled(any())).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, ownerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, ownerId, ProjectRole.OWNER, false)));
        when(projectAccessService.findProjectAccessSnapshot(projectId, adminId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, adminId, ProjectRole.ADMIN, false)));
        when(projectAccessService.findProjectAccessSnapshot(projectId, memberId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, memberId, ProjectRole.MEMBER, false)));
        when(roomRepository.findByIdAndProjectIdAndRoomType(channelId, projectId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(channel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, ownerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(ownerMembership));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, adminId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(adminMembership));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(channelId, memberId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(memberMembership));
        when(projectAccessService.findActiveMemberAccountIds(projectId, List.of(targetByMemberId)))
                .thenReturn(Set.of(targetByMemberId));
        when(projectAccessService.findActiveMemberAccountIds(projectId, List.of(targetByAdminId)))
                .thenReturn(Set.of(targetByAdminId));
        when(accountQueryService.findEnabledAccount(targetByMemberId))
                .thenReturn(Optional.of(new AccountSummary(targetByMemberId, "m@go.dev", "Target M", null, true)));
        when(accountQueryService.findEnabledAccount(targetByAdminId))
                .thenReturn(Optional.of(new AccountSummary(targetByAdminId, "a@go.dev", "Target A", null, true)));
        when(memberRepository.save(any(ChatRoomMemberDocument.class))).thenAnswer(inv -> inv.getArgument(0));
        when(roomRepository.save(any(ChatRoomDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        // Project MEMBER adds someone while requireApproval=true -> PENDING_APPROVAL
        ChatRoomMemberResponse pendingRes = channelService.addProjectChannelMember(
                projectId, channelId, memberId, new ChatRoomAddMemberRequest(targetByMemberId));
        assertThat(pendingRes.status()).isEqualTo(ChatMemberStatus.PENDING_APPROVAL.name());

        // Project ADMIN adds someone -> bypasses approval and becomes ACTIVE directly
        ChatRoomMemberResponse activeRes = channelService.addProjectChannelMember(
                projectId, channelId, adminId, new ChatRoomAddMemberRequest(targetByAdminId));
        assertThat(activeRes.status()).isEqualTo(ChatMemberStatus.ACTIVE.name());

        // Project MEMBER cannot toggle requireApproval or list join requests
        assertThatThrownBy(() -> channelService.updateProjectChannelSettings(
                        projectId, channelId, memberId, new ChatChannelUpdateRequest(false)))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThatThrownBy(() -> channelService.listProjectChannelJoinRequests(projectId, channelId, memberId))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

        // Project ADMIN lists pending requests and approves
        ChatRoomMemberDocument pendingDoc =
                newMember(channelId, projectId, targetByMemberId, ChatRoomRole.MEMBER);
        pendingDoc.setStatus(ChatMemberStatus.PENDING_APPROVAL);
        pendingDoc.setAddedBy(memberId);
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(channelId, ChatMemberStatus.PENDING_APPROVAL))
                .thenReturn(List.of(pendingDoc));
        when(accountQueryService.findAccountSummariesByIds(Set.of(targetByMemberId)))
                .thenReturn(Map.of(targetByMemberId, new AccountSummary(targetByMemberId, "m@go.dev", "Target M", null, true)));
        when(memberRepository.findById(pendingDoc.getId())).thenReturn(Optional.of(pendingDoc));

        List<ChatJoinRequestResponse> requests =
                channelService.listProjectChannelJoinRequests(projectId, channelId, adminId);
        assertThat(requests).hasSize(1);
        assertThat(requests.getFirst().accountId()).isEqualTo(targetByMemberId);

        ChatRoomMemberResponse approved = channelService.handleProjectChannelJoinRequest(
                projectId, channelId, pendingDoc.getId(), new ChatJoinRequestDecisionRequest(JoinDecision.APPROVE), ownerId);
        assertThat(approved.status()).isEqualTo(ChatMemberStatus.ACTIVE.name());
        assertThat(approved.approvedBy()).isEqualTo(ownerId);

        // Toggle requireApproval off by ADMIN
        ChatChannelDetailResponse updated = channelService.updateProjectChannelSettings(
                projectId, channelId, adminId, new ChatChannelUpdateRequest(false));
        assertThat(updated.requireApproval()).isFalse();
    }

    @Test
    void requireApproval_globalChannelMemberNeedsAdminApproval_andAdminCanReject() {
        UUID globalId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        UUID memberId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();

        ChatRoomDocument globalChannel = newChannel(globalId, null, false, "Community");
        globalChannel.setRequireApproval(true);
        ChatRoomMemberDocument adminMember = newMember(globalId, null, adminId, ChatRoomRole.ADMIN);
        ChatRoomMemberDocument regularMember = newMember(globalId, null, memberId, ChatRoomRole.MEMBER);

        when(accountQueryService.isAccountEnabled(any())).thenReturn(true);
        when(roomRepository.findByIdAndProjectIdIsNullAndRoomType(globalId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(globalChannel));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(globalId, adminId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(adminMember));
        when(memberRepository.findByRoomIdAndAccountIdAndStatus(globalId, memberId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(regularMember));
        when(accountQueryService.findEnabledAccount(targetId))
                .thenReturn(Optional.of(new AccountSummary(targetId, "g@go.dev", "Target G", null, true)));
        when(memberRepository.save(any(ChatRoomMemberDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        ChatRoomMemberResponse pending = channelService.addGlobalChannelMember(
                globalId, memberId, new ChatRoomAddMemberRequest(targetId));
        assertThat(pending.status()).isEqualTo(ChatMemberStatus.PENDING_APPROVAL.name());

        ChatRoomMemberDocument pendingDoc = newMember(globalId, null, targetId, ChatRoomRole.MEMBER);
        pendingDoc.setStatus(ChatMemberStatus.PENDING_APPROVAL);
        when(memberRepository.findById(pendingDoc.getId())).thenReturn(Optional.of(pendingDoc));

        ChatRoomMemberResponse rejected = channelService.handleGlobalChannelJoinRequest(
                globalId, pendingDoc.getId(), new ChatJoinRequestDecisionRequest(JoinDecision.REJECT), adminId);
        assertThat(rejected.status()).isEqualTo(ChatMemberStatus.REMOVED.name());
    }

    private static ChatRoomDocument newChannel(UUID id, UUID projectId, boolean isDefault, String name) {
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(id);
        room.setRoomType(ChatRoomType.CHANNEL);
        room.setProjectId(projectId);
        room.setDefault(isDefault);
        room.setStatus(ChatRoomStatus.ACTIVE);
        room.setName(name);
        room.setNameKey(projectId != null ? ChatRoomDocument.normalizeNameKey(name) : null);
        room.setCreatedBy(UUID.randomUUID());
        room.setCreatedAt(Instant.now());
        room.setUpdatedAt(Instant.now());
        return room;
    }

    private static ChatRoomMemberDocument newMember(UUID roomId, UUID projectId, UUID accountId, ChatRoomRole role) {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setId(UUID.randomUUID());
        member.setRoomId(roomId);
        member.setProjectId(projectId);
        member.setAccountId(accountId);
        member.setRoomRole(role);
        member.setStatus(ChatMemberStatus.ACTIVE);
        member.setAddedBy(accountId);
        member.setLastReadSeq(0L);
        member.setJoinedAt(Instant.now());
        return member;
    }
}
