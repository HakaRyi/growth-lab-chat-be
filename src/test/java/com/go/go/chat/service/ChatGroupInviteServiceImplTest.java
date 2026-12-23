package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatGroupInviteProperties;
import com.go.go.chat.dto.ChatGroupInviteLinkResponse;
import com.go.go.chat.dto.ChatGroupInvitePreviewResponse;
import com.go.go.chat.dto.ChatGroupJoinPreviewResponse;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.CreateGroupInviteLinkRequest;
import com.go.go.chat.entities.ChatGroupInviteLinkDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatGroupInviteLinkStatus;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatGroupInviteLinkRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.common.ErrorCode;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.FieldValidationException;
import com.go.go.exception.MembershipForbiddenException;
import com.go.go.exception.RateLimitExceededException;
import com.go.go.exception.ResourceNotFoundException;
import com.go.go.project.enums.ProjectRole;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

@ExtendWith(MockitoExtension.class)
class ChatGroupInviteServiceImplTest {

    @Mock
    private ChatAccessPolicy chatAccessPolicy;

    @Mock
    private ChatGroupService chatGroupService;

    @Mock
    private ChatRoomRepository roomRepository;

    @Mock
    private ChatRoomMemberRepository memberRepository;

    @Mock
    private ChatGroupInviteLinkRepository inviteLinkRepository;

    @Mock
    private MongoOperations mongoOperations;

    @Mock
    private AccountQueryService accountQueryService;

    @Mock
    private ChatRedisService chatRedisService;

    private ChatGroupInviteProperties inviteProperties;
    private ChatGroupInviteServiceImpl inviteService;

    private UUID projectId;
    private UUID groupId;
    private UUID adminId;
    private UUID callerId;

    @BeforeEach
    void setUp() {
        inviteProperties = new ChatGroupInviteProperties();
        inviteProperties.setDefaultExpiryMinutes(1440);
        inviteProperties.setMaxExpiryMinutes(10080);
        inviteProperties.setMaxAllowedUses(50);
        inviteProperties.setMaxActiveLinksPerGroup(5);
        inviteProperties.setCreateRateLimitPerMinute(5);
        inviteProperties.setRedeemRateLimitPerMinute(5);

        ChatRedisKeyBuilder keyBuilder = new ChatRedisKeyBuilder(new com.go.go.chat.config.ChatRedisProperties());
        lenient().when(chatRedisService.incrementAtomic(any(), any(Duration.class))).thenReturn(1L);
        ChatInviteRateLimiter rateLimiter = new ChatInviteRateLimiter(chatRedisService, keyBuilder, inviteProperties);

        inviteService = new ChatGroupInviteServiceImpl(
                chatAccessPolicy,
                chatGroupService,
                roomRepository,
                memberRepository,
                inviteLinkRepository,
                mongoOperations,
                accountQueryService,
                inviteProperties,
                rateLimiter);

        projectId = UUID.randomUUID();
        groupId = UUID.randomUUID();
        adminId = UUID.randomUUID();
        callerId = UUID.randomUUID();
    }

    @Test
    void createInviteLink_adminGeneratesRandomHashedTokenAndReturnsOneTimeRawToken() {
        ChatRoomDocument room = buildGroupRoom(groupId, projectId, false, false);
        ChatRoomMemberDocument adminMember = buildMember(groupId, adminId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE);

        when(chatAccessPolicy.requireGroupAdmin(projectId, groupId, adminId, true))
                .thenReturn(new AuthorizedRoomContext(room, adminMember, ProjectRole.MEMBER));
        when(inviteLinkRepository.findByRoomIdOrderByCreatedAtDesc(groupId)).thenReturn(List.of());
        when(inviteLinkRepository.save(any(ChatGroupInviteLinkDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(accountQueryService.findAccountSummariesByIds(List.of(adminId)))
                .thenReturn(Map.of(adminId, new AccountSummary(adminId, "Luan Admin", "luan@go.test", null, true)));

        ChatGroupInviteLinkResponse response = inviteService.createInviteLink(
                projectId, groupId, new CreateGroupInviteLinkRequest(60, 10, false), adminId);

        assertThat(response.inviteToken()).isNotBlank().hasSizeGreaterThanOrEqualTo(32);
        assertThat(response.invitePath()).isEqualTo("/chat/invite/" + response.inviteToken());
        assertThat(response.tokenPrefix()).endsWith("…");
        assertThat(response.maxUses()).isEqualTo(10);
        assertThat(response.usedCount()).isZero();
        assertThat(response.status()).isEqualTo("ACTIVE");
        assertThat(response.createdByDisplayName()).isEqualTo("Luan Admin");

        ArgumentCaptor<ChatGroupInviteLinkDocument> savedCaptor =
                ArgumentCaptor.forClass(ChatGroupInviteLinkDocument.class);
        verify(inviteLinkRepository).save(savedCaptor.capture());
        ChatGroupInviteLinkDocument saved = savedCaptor.getValue();
        assertThat(saved.getTokenHash()).isEqualTo(ChatGroupInviteServiceImpl.hashToken(response.inviteToken()));
        assertThat(saved.getTokenHash()).isNotEqualTo(response.inviteToken());
    }

    @Test
    void createInviteLink_nonAdminOrInvalidBoundsRejectedCleanly() {
        UUID globalGroupId = UUID.randomUUID();
        ChatRoomDocument globalRoom = buildGroupRoom(globalGroupId, null, false, false);
        ChatRoomMemberDocument regularMember =
                buildMember(globalGroupId, callerId, ChatRoomRole.MEMBER, ChatMemberStatus.ACTIVE);

        when(roomRepository.findByIdAndProjectIdIsNullAndRoomType(globalGroupId, ChatRoomType.GROUP))
                .thenReturn(Optional.of(globalRoom));
        when(memberRepository.findByRoomIdAndAccountId(globalGroupId, callerId))
                .thenReturn(Optional.of(regularMember));

        assertThatThrownBy(() -> inviteService.createInviteLink(
                        null, globalGroupId, new CreateGroupInviteLinkRequest(60, 5, false), callerId))
                .isInstanceOf(MembershipForbiddenException.class);

        ChatRoomDocument projectRoom = buildGroupRoom(groupId, projectId, false, false);
        ChatRoomMemberDocument adminMember = buildMember(groupId, adminId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE);
        when(chatAccessPolicy.requireGroupAdmin(projectId, groupId, adminId, true))
                .thenReturn(new AuthorizedRoomContext(projectRoom, adminMember, ProjectRole.MEMBER));

        assertThatThrownBy(() -> inviteService.createInviteLink(
                        projectId, groupId, new CreateGroupInviteLinkRequest(999999, 5, false), adminId))
                .isInstanceOf(FieldValidationException.class);
    }

    @Test
    void listInviteLinks_omitsRawTokensAndMarksExpiredOrExhausted() {
        ChatRoomDocument room = buildGroupRoom(groupId, projectId, false, false);
        ChatRoomMemberDocument adminMember = buildMember(groupId, adminId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE);
        when(chatAccessPolicy.requireGroupAdmin(projectId, groupId, adminId, false))
                .thenReturn(new AuthorizedRoomContext(room, adminMember, ProjectRole.MEMBER));

        ChatGroupInviteLinkDocument expired = new ChatGroupInviteLinkDocument();
        expired.setId(UUID.randomUUID());
        expired.setRoomId(groupId);
        expired.setTokenHash("hash-1");
        expired.setTokenPrefix("abcd1234…");
        expired.setCreatedBy(adminId);
        expired.setCreatedAt(Instant.now().minusSeconds(7200));
        expired.setExpiresAt(Instant.now().minusSeconds(60));
        expired.setStatus(ChatGroupInviteLinkStatus.ACTIVE);

        ChatGroupInviteLinkDocument exhausted = new ChatGroupInviteLinkDocument();
        exhausted.setId(UUID.randomUUID());
        exhausted.setRoomId(groupId);
        exhausted.setTokenHash("hash-2");
        exhausted.setTokenPrefix("efgh5678…");
        exhausted.setCreatedBy(adminId);
        exhausted.setCreatedAt(Instant.now().minusSeconds(3600));
        exhausted.setMaxUses(2);
        exhausted.setUsedCount(2);
        exhausted.setStatus(ChatGroupInviteLinkStatus.ACTIVE);

        when(inviteLinkRepository.findByRoomIdOrderByCreatedAtDesc(groupId)).thenReturn(List.of(expired, exhausted));
        when(accountQueryService.findAccountSummariesByIds(List.of(adminId)))
                .thenReturn(Map.of(adminId, new AccountSummary(adminId, "Luan Admin", "luan@go.test", null, true)));

        List<ChatGroupInviteLinkResponse> links = inviteService.listInviteLinks(projectId, groupId, adminId);

        assertThat(links).hasSize(2);
        assertThat(links.get(0).status()).isEqualTo("EXPIRED");
        assertThat(links.get(0).inviteToken()).isNull();
        assertThat(links.get(0).invitePath()).isNull();
        assertThat(links.get(1).status()).isEqualTo("EXHAUSTED");
        assertThat(links.get(1).inviteToken()).isNull();
    }

    @Test
    void revokeInviteLink_preventsSubsequentPreviewAndRedeem() {
        ChatRoomDocument room = buildGroupRoom(groupId, projectId, false, false);
        ChatRoomMemberDocument adminMember = buildMember(groupId, adminId, ChatRoomRole.ADMIN, ChatMemberStatus.ACTIVE);
        when(chatAccessPolicy.requireGroupAdmin(projectId, groupId, adminId, true))
                .thenReturn(new AuthorizedRoomContext(room, adminMember, ProjectRole.MEMBER));

        String rawToken = "secret-token-value-for-revoke-test";
        UUID linkId = UUID.randomUUID();
        ChatGroupInviteLinkDocument activeDoc = new ChatGroupInviteLinkDocument();
        activeDoc.setId(linkId);
        activeDoc.setRoomId(groupId);
        activeDoc.setProjectId(projectId);
        activeDoc.setTokenHash(ChatGroupInviteServiceImpl.hashToken(rawToken));
        activeDoc.setTokenPrefix("secret-t…");
        activeDoc.setCreatedBy(adminId);
        activeDoc.setCreatedAt(Instant.now());
        activeDoc.setStatus(ChatGroupInviteLinkStatus.ACTIVE);

        when(inviteLinkRepository.findByIdAndRoomId(linkId, groupId)).thenReturn(Optional.of(activeDoc));
        when(inviteLinkRepository.save(any(ChatGroupInviteLinkDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(accountQueryService.findAccountSummariesByIds(List.of(adminId)))
                .thenReturn(Map.of(adminId, new AccountSummary(adminId, "Luan Admin", "luan@go.test", null, true)));

        ChatGroupInviteLinkResponse revoked = inviteService.revokeInviteLink(projectId, groupId, linkId, adminId);
        assertThat(revoked.status()).isEqualTo("REVOKED");
        assertThat(revoked.revokedBy()).isEqualTo(adminId);

        when(inviteLinkRepository.findByTokenHash(ChatGroupInviteServiceImpl.hashToken(rawToken)))
                .thenReturn(Optional.of(activeDoc));
        assertThatThrownBy(() -> inviteService.previewInviteByToken(rawToken, callerId))
                .isInstanceOf(BusinessConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVITE_LINK_REVOKED);
        assertThatThrownBy(() -> inviteService.redeemInviteByToken(rawToken, callerId))
                .isInstanceOf(BusinessConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVITE_LINK_REVOKED);
    }

    @Test
    void redeemInviteByToken_duplicateActiveMemberRejectedWithoutConsumingUseSlot() {
        String rawToken = "valid-invite-token-for-duplicate-check";
        ChatGroupInviteLinkDocument link = new ChatGroupInviteLinkDocument();
        link.setId(UUID.randomUUID());
        link.setRoomId(groupId);
        link.setProjectId(projectId);
        link.setTokenHash(ChatGroupInviteServiceImpl.hashToken(rawToken));
        link.setTokenPrefix("valid-in…");
        link.setStatus(ChatGroupInviteLinkStatus.ACTIVE);
        link.setMaxUses(3);
        link.setUsedCount(0);

        ChatRoomDocument room = buildGroupRoom(groupId, projectId, true, false);
        ChatRoomMemberDocument existing = buildMember(groupId, callerId, ChatRoomRole.MEMBER, ChatMemberStatus.ACTIVE);

        doNothing().when(chatAccessPolicy).requireEnabledCaller(callerId);
        when(chatAccessPolicy.requireProjectReadAccess(projectId, callerId)).thenReturn(ProjectRole.MEMBER);
        when(inviteLinkRepository.findByTokenHash(link.getTokenHash())).thenReturn(Optional.of(link));
        when(roomRepository.findById(groupId)).thenReturn(Optional.of(room));
        when(memberRepository.findByRoomIdAndAccountId(groupId, callerId)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> inviteService.redeemInviteByToken(rawToken, callerId))
                .isInstanceOf(BusinessConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBERSHIP_ALREADY_EXISTS);
        verifyNoInteractions(mongoOperations, chatGroupService);
    }

    @Test
    void redeemInviteByToken_validSingleUseRespectsRequireApprovalAndMarksExhausted() {
        String rawToken = "valid-single-use-approval-token";
        UUID linkId = UUID.randomUUID();
        ChatGroupInviteLinkDocument link = new ChatGroupInviteLinkDocument();
        link.setId(linkId);
        link.setRoomId(groupId);
        link.setProjectId(null);
        link.setTokenHash(ChatGroupInviteServiceImpl.hashToken(rawToken));
        link.setTokenPrefix("valid-si…");
        link.setStatus(ChatGroupInviteLinkStatus.ACTIVE);
        link.setMaxUses(1);
        link.setUsedCount(0);

        ChatGroupInviteLinkDocument incremented = new ChatGroupInviteLinkDocument();
        incremented.setId(linkId);
        incremented.setRoomId(groupId);
        incremented.setMaxUses(1);
        incremented.setUsedCount(1);
        incremented.setStatus(ChatGroupInviteLinkStatus.ACTIVE);

        ChatRoomDocument globalRoom = buildGroupRoom(groupId, null, true, false);
        ChatRoomMemberResponse pendingResponse = new ChatRoomMemberResponse(
                UUID.randomUUID(),
                groupId,
                callerId,
                "Caller",
                null,
                ChatRoomRole.MEMBER.name(),
                null,
                ChatMemberStatus.PENDING_APPROVAL.name(),
                callerId,
                null,
                0L,
                Instant.now());

        when(inviteLinkRepository.findByTokenHash(link.getTokenHash())).thenReturn(Optional.of(link));
        when(roomRepository.findById(groupId)).thenReturn(Optional.of(globalRoom));
        when(memberRepository.findByRoomIdAndAccountId(groupId, callerId)).thenReturn(Optional.empty());
        when(mongoOperations.findAndModify(
                        any(Query.class),
                        any(Update.class),
                        any(FindAndModifyOptions.class),
                        eq(ChatGroupInviteLinkDocument.class)))
                .thenReturn(incremented);
        when(chatGroupService.joinGroupByLink(null, groupId, callerId)).thenReturn(pendingResponse);

        ChatRoomMemberResponse actual = inviteService.redeemInviteByToken(rawToken, callerId);

        assertThat(actual.status()).isEqualTo(ChatMemberStatus.PENDING_APPROVAL.name());
        verify(chatGroupService).joinGroupByLink(null, groupId, callerId);
        verify(mongoOperations).updateFirst(any(Query.class), any(Update.class), eq(ChatGroupInviteLinkDocument.class));
        verify(mongoOperations, never()).remove(any(), eq(ChatGroupInviteLinkDocument.class));
    }

    @Test
    void previewInviteByToken_exceedingRateLimitThrowsRateLimitExceeded() {
        when(chatRedisService.incrementAtomic(any(), any(Duration.class))).thenReturn(21L);

        assertThatThrownBy(() -> inviteService.previewInviteByToken("any-token", callerId))
                .isInstanceOf(RateLimitExceededException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RATE_LIMIT_EXCEEDED);
        verifyNoInteractions(inviteLinkRepository);
    }

    @Test
    void previewInviteByToken_unknownTokenThrowsInviteLinkNotFound() {
        when(inviteLinkRepository.findByTokenHash(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inviteService.previewInviteByToken("unknown-token", callerId))
                .isInstanceOf(ResourceNotFoundException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVITE_LINK_NOT_FOUND);
    }

    @Test
    void previewAndRedeem_nonProjectMemberMappedTo403ProjectAccessDenied() {
        String rawToken = "project-group-token-for-outsider";
        ChatGroupInviteLinkDocument link = new ChatGroupInviteLinkDocument();
        link.setId(UUID.randomUUID());
        link.setRoomId(groupId);
        link.setProjectId(projectId);
        link.setTokenHash(ChatGroupInviteServiceImpl.hashToken(rawToken));
        link.setTokenPrefix("project-…");
        link.setStatus(ChatGroupInviteLinkStatus.ACTIVE);

        ChatRoomDocument room = buildGroupRoom(groupId, projectId, false, false);

        when(inviteLinkRepository.findByTokenHash(link.getTokenHash())).thenReturn(Optional.of(link));
        when(roomRepository.findById(groupId)).thenReturn(Optional.of(room));
        when(chatAccessPolicy.requireProjectReadAccess(projectId, callerId))
                .thenThrow(new ResourceNotFoundException("Project was not found"));

        assertThatThrownBy(() -> inviteService.previewInviteByToken(rawToken, callerId))
                .isInstanceOf(MembershipForbiddenException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PROJECT_ACCESS_DENIED);
        assertThatThrownBy(() -> inviteService.redeemInviteByToken(rawToken, callerId))
                .isInstanceOf(MembershipForbiddenException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PROJECT_ACCESS_DENIED);
    }

    private static ChatRoomDocument buildGroupRoom(UUID roomId, UUID projectId, boolean requireApproval, boolean isDefault) {
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setProjectId(projectId);
        room.setRoomType(ChatRoomType.GROUP);
        room.setName("Invite Group");
        room.setRequireApproval(requireApproval);
        room.setDefault(isDefault);
        return room;
    }

    private static ChatRoomMemberDocument buildMember(
            UUID roomId, UUID accountId, ChatRoomRole role, ChatMemberStatus status) {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setId(UUID.randomUUID());
        member.setRoomId(roomId);
        member.setAccountId(accountId);
        member.setRoomRole(role);
        member.setStatus(status);
        return member;
    }
}
