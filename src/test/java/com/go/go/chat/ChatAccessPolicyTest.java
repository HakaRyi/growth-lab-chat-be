package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatAccessPolicyImpl;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.common.ErrorCode;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.common.authorization.ProjectAccessService.ProjectAccessSnapshot;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.MembershipForbiddenException;
import com.go.go.exception.ResourceNotFoundException;
import com.go.go.project.enums.ProjectRole;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class ChatAccessPolicyTest {

    @Mock
    private AccountQueryService accountQueryService;

    @Mock
    private ProjectAccessService projectAccessService;

    @Mock
    private ChatRoomRepository chatRoomRepository;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    private ChatAccessPolicyImpl policy;

    private UUID callerId;
    private UUID otherUserId;
    private UUID roomId;
    private UUID projectId;

    @BeforeEach
    void setUp() {
        policy = new ChatAccessPolicyImpl(
                accountQueryService, projectAccessService, chatRoomRepository, chatRoomMemberRepository);
        callerId = UUID.randomUUID();
        otherUserId = UUID.randomUUID();
        roomId = UUID.randomUUID();
        projectId = UUID.randomUUID();
    }

    @Test
    void requireEnabledCaller_allowsEnabledAndThrows401WhenDisabledOrNull() {
        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(true);
        policy.requireEnabledCaller(callerId);

        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(false);
        assertThatThrownBy(() -> policy.requireEnabledCaller(callerId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> policy.requireEnabledCaller(null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void requireEnabledDmTarget_throwsAccountNotFoundWhenMissingOrDisabled() {
        when(accountQueryService.isAccountEnabled(otherUserId)).thenReturn(true);
        policy.requireEnabledDmTarget(otherUserId);

        when(accountQueryService.isAccountEnabled(otherUserId)).thenReturn(false);
        assertThatThrownBy(() -> policy.requireEnabledDmTarget(otherUserId))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ACCOUNT_NOT_FOUND));

        assertThatThrownBy(() -> policy.requireEnabledDmTarget(null))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ACCOUNT_NOT_FOUND));
    }

    @Test
    void requireRoomReadAccess_andRequireCanSendMessage_workForDmAndSelfChat() {
        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(true);
        when(accountQueryService.isAccountEnabled(otherUserId)).thenReturn(true);
        ChatRoomDocument dmRoom = dmRoom();
        ChatRoomMemberDocument dmMember = member();
        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(dmRoom));
        when(chatRoomMemberRepository.findByRoomIdAndAccountIdAndStatus(
                        roomId, callerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(dmMember));

        AuthorizedRoomContext readContext = policy.requireRoomReadAccess(roomId, callerId);
        assertThat(readContext.room()).isSameAs(dmRoom);
        assertThat(readContext.member()).isSameAs(dmMember);
        assertThat(readContext.projectRole()).isNull();

        AuthorizedRoomContext sendContext = policy.requireCanSendMessage(roomId, callerId);
        assertThat(sendContext.room()).isSameAs(dmRoom);
        assertThat(sendContext.projectRole()).isNull();
    }

    @Test
    void requireRoomReadAccess_checks401Before404AndRejectsNonDmRooms() {
        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(false);
        assertThatThrownBy(() -> policy.requireRoomReadAccess(roomId, callerId))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                        .isEqualTo(HttpStatus.UNAUTHORIZED));
        verifyNoInteractions(chatRoomRepository, chatRoomMemberRepository);

        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(true);
        assertResourceNotFound(() -> policy.requireRoomReadAccess(null, callerId));

        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.empty());
        assertResourceNotFound(() -> policy.requireRoomReadAccess(roomId, callerId));

        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(dmRoom()));
        when(chatRoomMemberRepository.findByRoomIdAndAccountIdAndStatus(
                        roomId, callerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.empty());
        assertResourceNotFound(() -> policy.requireRoomReadAccess(roomId, callerId));

        ChatRoomDocument channelRoom = new ChatRoomDocument();
        channelRoom.setId(roomId);
        channelRoom.setRoomType(ChatRoomType.CHANNEL);
        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(channelRoom));
        assertResourceNotFound(() -> policy.requireRoomReadAccess(roomId, callerId));

        when(chatRoomMemberRepository.findByRoomIdAndAccountIdAndStatus(
                        roomId, callerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(member()));
        assertThat(policy.requireRoomReadAccess(roomId, callerId).room().getRoomType())
                .isEqualTo(ChatRoomType.CHANNEL);
        assertResourceNotFound(() -> policy.requireCanSendMessage(roomId, callerId));
    }

    @Test
    void requireCanEditMessage_respectsPriorityOrderAndAuthorAndRevokedRules() {
        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(true);
        when(accountQueryService.isAccountEnabled(otherUserId)).thenReturn(true);
        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(dmRoom()));
        when(chatRoomMemberRepository.findByRoomIdAndAccountIdAndStatus(
                        roomId, callerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(member()));

        assertResourceNotFound(() -> policy.requireCanEditMessage(roomId, null, callerId));
        assertResourceNotFound(() -> policy.requireCanEditMessage(
                roomId, message(UUID.randomUUID(), otherUserId, Instant.now()), callerId));

        // 403 author mismatch checked BEFORE 409 MESSAGE_ALREADY_REVOKED
        assertForbidden(() -> policy.requireCanEditMessage(
                roomId, message(roomId, otherUserId, Instant.now()), callerId));

        // 409 MESSAGE_ALREADY_REVOKED for own revoked message
        assertConflict(
                () -> policy.requireCanEditMessage(roomId, message(roomId, callerId, Instant.now()), callerId),
                ErrorCode.MESSAGE_ALREADY_REVOKED);

        // Author active message -> OK
        assertThat(policy.requireCanEditMessage(roomId, message(roomId, callerId, null), callerId)
                        .room()
                        .getRoomType())
                .isEqualTo(ChatRoomType.DM);
    }

    @Test
    void requireCanRevokeMessage_enforcesDmAuthorOnlyAndRevokedRules() {
        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(true);
        when(accountQueryService.isAccountEnabled(otherUserId)).thenReturn(true);
        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(dmRoom()));
        when(chatRoomMemberRepository.findByRoomIdAndAccountIdAndStatus(
                        roomId, callerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(member()));

        assertResourceNotFound(() -> policy.requireCanRevokeMessage(roomId, null, callerId));
        assertResourceNotFound(() -> policy.requireCanRevokeMessage(
                roomId, message(UUID.randomUUID(), callerId, null), callerId));

        assertThat(policy.requireCanRevokeMessage(roomId, message(roomId, callerId, null), callerId))
                .isNotNull();

        assertForbidden(() -> policy.requireCanRevokeMessage(
                roomId, message(roomId, otherUserId, Instant.now()), callerId));

        assertConflict(
                () -> policy.requireCanRevokeMessage(roomId, message(roomId, callerId, Instant.now()), callerId),
                ErrorCode.MESSAGE_ALREADY_REVOKED);
    }

    @Test
    void channelManagementMethods_enforceOwnerAdminMemberAndArchiveRules() {
        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(true);

        // Project OWNER vs MEMBER for channel creation
        when(projectAccessService.findProjectAccessSnapshot(projectId, callerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, callerId, ProjectRole.OWNER, false)));
        assertThat(policy.requireProjectOwnerForChannel(projectId, callerId, true)).isEqualTo(ProjectRole.OWNER);

        when(projectAccessService.findProjectAccessSnapshot(projectId, callerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, callerId, ProjectRole.MEMBER, false)));
        assertForbidden(() -> policy.requireProjectOwnerForChannel(projectId, callerId, false));

        when(projectAccessService.findProjectAccessSnapshot(projectId, callerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, callerId, ProjectRole.OWNER, true)));
        assertConflict(
                () -> policy.requireProjectOwnerForChannel(projectId, callerId, true),
                ErrorCode.PROJECT_ARCHIVED);

        // Project channel member & add-member checks
        ChatRoomDocument projectChannel = new ChatRoomDocument();
        projectChannel.setId(roomId);
        projectChannel.setProjectId(projectId);
        projectChannel.setRoomType(ChatRoomType.CHANNEL);
        projectChannel.setStatus(ChatRoomStatus.ACTIVE);

        ChatRoomMemberDocument channelMember = member();
        when(projectAccessService.findProjectAccessSnapshot(projectId, callerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, callerId, ProjectRole.OWNER, false)));
        when(chatRoomRepository.findByIdAndProjectIdAndRoomType(roomId, projectId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(projectChannel));
        when(chatRoomMemberRepository.findByRoomIdAndAccountIdAndStatus(
                        roomId, callerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(channelMember));

        assertThat(policy.requireCanAddChannelMember(projectId, roomId, callerId).room())
                .isSameAs(projectChannel);
        assertThat(policy.requireChannelMember(projectId, roomId, callerId, true).projectRole())
                .isEqualTo(ProjectRole.OWNER);

        when(projectAccessService.findProjectAccessSnapshot(projectId, callerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, callerId, ProjectRole.MEMBER, false)));
        assertForbidden(() -> policy.requireCanAddChannelMember(projectId, roomId, callerId));

        projectChannel.setArchivedAt(Instant.now());
        projectChannel.setStatus(ChatRoomStatus.ARCHIVED);
        assertThat(policy.requireChannelMember(projectId, roomId, callerId, false)).isNotNull();
        assertConflict(
                () -> policy.requireChannelMember(projectId, roomId, callerId, true),
                ErrorCode.CHANNEL_ARCHIVED);

        // Global channel member & ADMIN checks
        ChatRoomDocument globalChannel = new ChatRoomDocument();
        globalChannel.setId(roomId);
        globalChannel.setRoomType(ChatRoomType.CHANNEL);
        globalChannel.setStatus(ChatRoomStatus.ACTIVE);

        when(chatRoomRepository.findByIdAndProjectIdIsNullAndRoomType(roomId, ChatRoomType.CHANNEL))
                .thenReturn(Optional.of(globalChannel));
        assertThat(policy.requireGlobalChannelMember(roomId, callerId, true).projectRole()).isNull();
        assertForbidden(() -> policy.requireGlobalChannelAdmin(roomId, callerId, true));
        assertForbidden(() -> policy.requireCanAddChannelMember(null, roomId, callerId));

        channelMember.setRoomRole(ChatRoomRole.ADMIN);
        assertThat(policy.requireGlobalChannelAdmin(roomId, callerId, true).member())
                .isSameAs(channelMember);
        assertThat(policy.requireCanAddChannelMember(null, roomId, callerId).room())
                .isSameAs(globalChannel);
    }

    @Test
    void projectAccess_enforcesMembershipAndProjectArchived() {
        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, callerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, callerId, ProjectRole.MEMBER, false)));

        assertThat(policy.requireProjectReadAccess(projectId, callerId)).isEqualTo(ProjectRole.MEMBER);
        assertThat(policy.requireProjectWriteAccess(projectId, callerId)).isEqualTo(ProjectRole.MEMBER);

        when(projectAccessService.findProjectAccessSnapshot(projectId, callerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, callerId, ProjectRole.OWNER, true)));
        assertThat(policy.requireProjectReadAccess(projectId, callerId)).isEqualTo(ProjectRole.OWNER);
        assertConflict(() -> policy.requireProjectWriteAccess(projectId, callerId), ErrorCode.PROJECT_ARCHIVED);

        when(projectAccessService.findProjectAccessSnapshot(projectId, callerId)).thenReturn(Optional.empty());
        assertResourceNotFound(() -> policy.requireProjectReadAccess(projectId, callerId));
    }

    @Test
    void groupMessagingAndAdmin_enforceStatusArchivedVisibleFromSeqAndAdminRevoke() {
        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(true);
        when(projectAccessService.findProjectAccessSnapshot(projectId, callerId))
                .thenReturn(Optional.of(new ProjectAccessSnapshot(projectId, callerId, ProjectRole.MEMBER, false)));

        ChatRoomDocument groupRoom = new ChatRoomDocument();
        groupRoom.setId(roomId);
        groupRoom.setRoomType(ChatRoomType.GROUP);
        groupRoom.setProjectId(projectId);
        groupRoom.setStatus(ChatRoomStatus.ACTIVE);

        ChatRoomMemberDocument adminMember = member();
        adminMember.setRoomRole(ChatRoomRole.ADMIN);
        adminMember.setVisibleFromSeq(10L);

        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(groupRoom));
        when(chatRoomMemberRepository.findByRoomIdAndAccountIdAndStatus(
                        roomId, callerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(adminMember));

        // Active group: read, send, admin, leave all succeed
        assertThat(policy.requireRoomReadAccess(roomId, callerId).projectRole()).isEqualTo(ProjectRole.MEMBER);
        assertThat(policy.requireCanSendMessage(roomId, callerId).room()).isSameAs(groupRoom);
        assertThat(policy.requireGroupAdmin(projectId, roomId, callerId, true).member()).isSameAs(adminMember);
        assertThat(policy.requireCanLeaveGroup(projectId, roomId, callerId).room()).isSameAs(groupRoom);

        // Scope mismatch (calling global group with project group id) -> 404
        assertResourceNotFound(() -> policy.requireGroupAdmin(null, roomId, callerId, true));

        // VisibleFromSeq hides messages with seq <= 10 (404)
        ChatMessageDocument hiddenMsg = message(roomId, otherUserId, null);
        hiddenMsg.setSeq(10L);
        assertResourceNotFound(() -> policy.requireCanRevokeMessage(roomId, hiddenMsg, callerId));

        // Group ADMIN can revoke another member's visible message, but cannot edit it
        ChatMessageDocument visibleOtherMsg = message(roomId, otherUserId, null);
        visibleOtherMsg.setSeq(11L);
        assertThat(policy.requireCanRevokeMessage(roomId, visibleOtherMsg, callerId)).isNotNull();
        assertForbidden(() -> policy.requireCanEditMessage(roomId, visibleOtherMsg, callerId));

        // PENDING_ACTIVATION / SUSPENDED_MIN_MEMBERS blocks messaging with 409 RESOURCE_CONFLICT
        groupRoom.setStatus(ChatRoomStatus.SUSPENDED_MIN_MEMBERS);
        assertConflict(() -> policy.requireCanSendMessage(roomId, callerId), ErrorCode.RESOURCE_CONFLICT);

        // ARCHIVED group blocks messaging & writable admin ops with 409 GROUP_ARCHIVED, allows read
        groupRoom.setStatus(ChatRoomStatus.ARCHIVED);
        assertThat(policy.requireRoomReadAccess(roomId, callerId)).isNotNull();
        assertConflict(() -> policy.requireCanSendMessage(roomId, callerId), ErrorCode.GROUP_ARCHIVED);
        assertConflict(() -> policy.requireGroupAdmin(projectId, roomId, callerId, true), ErrorCode.GROUP_ARCHIVED);
        assertThat(policy.requireGroupAdmin(projectId, roomId, callerId, false)).isNotNull();
        assertConflict(() -> policy.requireCanLeaveGroup(projectId, roomId, callerId), ErrorCode.GROUP_ARCHIVED);

        // Regular MEMBER cannot run requireGroupAdmin -> 403
        groupRoom.setStatus(ChatRoomStatus.ACTIVE);
        adminMember.setRoomRole(ChatRoomRole.MEMBER);
        assertForbidden(() -> policy.requireGroupAdmin(projectId, roomId, callerId, true));
    }

    @Test
    void dmWriteOperations_throwAccountNotFoundWhenPeerDisabled_whileReadRemainsAllowed() {
        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(true);
        when(accountQueryService.isAccountEnabled(otherUserId)).thenReturn(false);
        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(dmRoom()));
        when(chatRoomMemberRepository.findByRoomIdAndAccountIdAndStatus(
                        roomId, callerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(member()));

        assertThat(policy.requireRoomReadAccess(roomId, callerId)).isNotNull();

        assertThatThrownBy(() -> policy.requireCanSendMessage(roomId, callerId))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ACCOUNT_NOT_FOUND));

        ChatMessageDocument activeOwnMessage = message(roomId, callerId, null);
        assertThatThrownBy(() -> policy.requireCanEditMessage(roomId, activeOwnMessage, callerId))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ACCOUNT_NOT_FOUND));

        assertThatThrownBy(() -> policy.requireCanRevokeMessage(roomId, activeOwnMessage, callerId))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ACCOUNT_NOT_FOUND));
    }

    @Test
    void selfChatWriteOperations_allowWhenOnlyCallerEnabled() {
        when(accountQueryService.isAccountEnabled(callerId)).thenReturn(true);
        ChatRoomDocument selfRoom = new ChatRoomDocument();
        selfRoom.setId(roomId);
        selfRoom.setRoomType(ChatRoomType.DM);
        selfRoom.setDirectKey(ChatRoomDocument.buildDirectKey(callerId, callerId));
        when(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(selfRoom));
        when(chatRoomMemberRepository.findByRoomIdAndAccountIdAndStatus(
                        roomId, callerId, ChatMemberStatus.ACTIVE))
                .thenReturn(Optional.of(member()));

        ChatMessageDocument ownMessage = message(roomId, callerId, null);
        assertThat(policy.requireCanSendMessage(roomId, callerId)).isNotNull();
        assertThat(policy.requireCanEditMessage(roomId, ownMessage, callerId)).isNotNull();
        assertThat(policy.requireCanRevokeMessage(roomId, ownMessage, callerId)).isNotNull();
    }

    private ChatRoomDocument dmRoom() {
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setRoomType(ChatRoomType.DM);
        room.setDirectKey(ChatRoomDocument.buildDirectKey(callerId, otherUserId));
        return room;
    }

    private ChatRoomMemberDocument member() {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setId(UUID.randomUUID());
        member.setRoomId(roomId);
        member.setAccountId(callerId);
        member.setRoomRole(ChatRoomRole.MEMBER);
        member.setStatus(ChatMemberStatus.ACTIVE);
        return member;
    }

    private ChatMessageDocument message(UUID msgRoomId, UUID senderId, Instant revokedAt) {
        ChatMessageDocument msg = new ChatMessageDocument();
        msg.setId(UUID.randomUUID());
        msg.setRoomId(msgRoomId);
        msg.setSenderAccountId(senderId);
        msg.setRevokedAt(revokedAt);
        return msg;
    }

    private static void assertResourceNotFound(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(ex -> assertThat(((ResourceNotFoundException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
    }

    private static void assertConflict(
            org.assertj.core.api.ThrowableAssert.ThrowingCallable action, ErrorCode expectedCode) {
        assertThatThrownBy(action)
                .isInstanceOf(BusinessConflictException.class)
                .satisfies(ex -> assertThat(((BusinessConflictException) ex).getErrorCode())
                        .isEqualTo(expectedCode));
    }

    private static void assertForbidden(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(MembershipForbiddenException.class)
                .satisfies(ex -> assertThat(((MembershipForbiddenException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PROJECT_ACCESS_DENIED));
    }
}
