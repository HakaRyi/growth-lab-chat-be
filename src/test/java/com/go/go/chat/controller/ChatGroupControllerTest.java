package com.go.go.chat.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.go.go.chat.contract.ChatRoomSummaryResponse;
import com.go.go.chat.dto.ChatGroupDetailResponse;
import com.go.go.chat.dto.ChatGroupInviteLinkResponse;
import com.go.go.chat.dto.ChatGroupInvitePreviewResponse;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.service.ChatGroupInviteService;
import com.go.go.chat.service.ChatGroupService;
import com.go.go.chat.service.ChatGroupService.GroupCreateResult;
import com.go.go.common.ErrorCode;
import com.go.go.common.security.AuthenticatedAccountResolver;
import com.go.go.exception.AppException;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.GlobalExceptionHandler;
import com.go.go.exception.MembershipForbiddenException;
import com.go.go.exception.RateLimitExceededException;
import com.go.go.exception.ResourceNotFoundException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ChatGroupControllerTest {

    private final ChatGroupService groupService = mock(ChatGroupService.class);
    private final ChatGroupInviteService groupInviteService = mock(ChatGroupInviteService.class);
    private final AuthenticatedAccountResolver accountResolver = mock(AuthenticatedAccountResolver.class);
    private final UUID projectId = UUID.randomUUID();
    private final UUID groupId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new ChatGroupController(groupService, groupInviteService, accountResolver),
                        new GlobalChatGroupController(groupService, groupInviteService, accountResolver),
                        new ChatGroupInviteController(groupInviteService, accountResolver))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        when(accountResolver.requireAccountId(any())).thenReturn(actorId);
    }

    @Test
    void createGroupReturns201WhenNewAnd200OnIdempotentRetry() throws Exception {
        ChatGroupDetailResponse detail = new ChatGroupDetailResponse(
                groupId, "GROUP", projectId, false, ChatRoomStatus.ACTIVE, "Backend Team", null, false,
                0L, 0L, 0L, null, actorId, Instant.now(), List.of());
        when(groupService.createGroup(eq(projectId), any(), eq("idem-1"), eq(actorId)))
                .thenReturn(new GroupCreateResult(detail, true))
                .thenReturn(new GroupCreateResult(detail, false));

        String payload = """
                {"name":"Backend Team","memberAccountIds":[],"requireApproval":false}
                """;
        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-groups", projectId)
                        .header("Idempotency-Key", "idem-1")
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").value(groupId.toString()))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-groups", projectId)
                        .header("Idempotency-Key", "idem-1")
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roomId").value(groupId.toString()));
    }

    @Test
    void globalChatGroupControllerRoutesRequestsWithNullProjectId() throws Exception {
        ChatGroupDetailResponse globalDetail = new ChatGroupDetailResponse(
                groupId, "GROUP", null, false, ChatRoomStatus.ACTIVE, "Global Trio", null, false,
                0L, 0L, 0L, null, actorId, Instant.now(), List.of());
        when(groupService.createGroup(isNull(), any(), isNull(), eq(actorId)))
                .thenReturn(new GroupCreateResult(globalDetail, true));

        mockMvc.perform(post("/api/v1/chat/groups")
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Global Trio","memberAccountIds":[],"requireApproval":false}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.roomId").value(groupId.toString()))
                .andExpect(jsonPath("$.data.defaultGroup").value(false));
    }

    @Test
    void createGroupRejectsBlankNameWith400ValidationFailed() throws Exception {
        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-groups", projectId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"   ","memberAccountIds":[],"requireApproval":false}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        verifyNoInteractions(groupService);
    }

    @Test
    void listMyGroupsUsesPhase05ChatRoomPageResponseContract() throws Exception {
        ChatRoomSummaryResponse summary = new ChatRoomSummaryResponse(
                groupId, "GROUP", projectId, false, "Backend", 4L, 2L, 2L, false, Instant.now(), null);
        when(groupService.listMyGroups(projectId, false, 0, 20, actorId))
                .thenReturn(new ChatRoomPageResponse<>(List.of(summary), 0, 20, 1L, 1, true, true));

        mockMvc.perform(get("/api/v1/projects/{projectId}/chat-groups", projectId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.items[0].roomId").value(groupId.toString()))
                .andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    void addMemberReturns202WhenPendingApproval() throws Exception {
        UUID targetId = UUID.randomUUID();
        when(groupService.addMember(eq(projectId), eq(groupId), any(), eq(actorId)))
                .thenReturn(new ChatRoomMemberResponse(
                        UUID.randomUUID(), groupId, targetId, "Khang", null,
                        "MEMBER", null, "PENDING_APPROVAL", actorId, null, 0L, Instant.now()));

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-groups/{groupId}/members", projectId, groupId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"" + targetId + "\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"));
    }

    @Test
    void mapsChatErrorCodesProperlyTo400And403And404And409() throws Exception {
        when(groupService.getGroupDetail(projectId, groupId, actorId))
                .thenThrow(new ResourceNotFoundException("Not found"));
        mockMvc.perform(get("/api/v1/projects/{projectId}/chat-groups/{groupId}", projectId, groupId)
                        .with(user(actorId.toString())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        when(groupService.listJoinRequests(projectId, groupId, actorId))
                .thenThrow(new MembershipForbiddenException(ErrorCode.PROJECT_ACCESS_DENIED, "Admin only"));
        mockMvc.perform(get("/api/v1/projects/{projectId}/chat-groups/{groupId}/join-requests", projectId, groupId)
                        .with(user(actorId.toString())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_ACCESS_DENIED"));

        when(groupService.updateGroup(eq(projectId), eq(groupId), any(), eq(actorId)))
                .thenThrow(new BusinessConflictException(ErrorCode.GROUP_ARCHIVED, "Archived"));
        mockMvc.perform(patch("/api/v1/projects/{projectId}/chat-groups/{groupId}", projectId, groupId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("GROUP_ARCHIVED"));

        org.mockito.Mockito.doThrow(new AppException(ErrorCode.ADMIN_TRANSFER_REQUIRED, "Transfer admin"))
                .when(groupService).leaveGroup(projectId, groupId, actorId);
        mockMvc.perform(delete("/api/v1/projects/{projectId}/chat-groups/{groupId}/members/me", projectId, groupId)
                        .with(user(actorId.toString())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ADMIN_TRANSFER_REQUIRED"));

        verify(groupService).leaveGroup(projectId, groupId, actorId);
    }

    @Test
    void archiveGroupEndpointsDelegateForProjectAndGlobalGroups() throws Exception {
        ChatGroupDetailResponse projectArchived = new ChatGroupDetailResponse(
                groupId, "GROUP", projectId, false, ChatRoomStatus.ARCHIVED, "Backend", null, false,
                0L, 0L, 0L, Instant.now(), actorId, Instant.now(), List.of());
        ChatGroupDetailResponse globalArchived = new ChatGroupDetailResponse(
                groupId, "GROUP", null, false, ChatRoomStatus.ARCHIVED, "Global", null, false,
                0L, 0L, 0L, Instant.now(), actorId, Instant.now(), List.of());

        when(groupService.archiveGroup(projectId, groupId, actorId)).thenReturn(projectArchived);
        when(groupService.archiveGroup(null, groupId, actorId)).thenReturn(globalArchived);

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-groups/{groupId}/archive", projectId, groupId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"));

        mockMvc.perform(post("/api/v1/chat/groups/{groupId}/archive", groupId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"));
    }

    @Test
    void inviteLinkEndpointsDelegateAndMap429RetryAfter() throws Exception {
        UUID linkId = UUID.randomUUID();
        ChatGroupInviteLinkResponse created = new ChatGroupInviteLinkResponse(
                linkId, groupId, projectId, "abcd1234…", "tok-123", "/chat/invite/tok-123",
                actorId, "Luan", Instant.now(), Instant.now().plusSeconds(3600), 5, 0, "ACTIVE", null, null);
        when(groupInviteService.createInviteLink(eq(projectId), eq(groupId), any(), eq(actorId)))
                .thenReturn(created);
        when(groupInviteService.listInviteLinks(isNull(), eq(groupId), eq(actorId)))
                .thenReturn(List.of());
        when(groupInviteService.previewInviteByToken(eq("tok-123"), eq(actorId)))
                .thenReturn(new ChatGroupInvitePreviewResponse(
                        groupId, projectId, "Backend Team", null, 3, false, false, false, "NONE", null,
                        null, 5, 0));
        when(groupInviteService.redeemInviteByToken(eq("tok-limited"), eq(actorId)))
                .thenThrow(new RateLimitExceededException("Rate limit", 42));

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-groups/{groupId}/invite-links", projectId, groupId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expiresInMinutes\":60,\"maxUses\":5}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.inviteToken").value("tok-123"));

        mockMvc.perform(get("/api/v1/chat/groups/{groupId}/invite-links", groupId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());

        mockMvc.perform(get("/api/v1/chat/group-invites/{token}/preview", "tok-123")
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Backend Team"));

        mockMvc.perform(post("/api/v1/chat/group-invites/{token}/join", "tok-limited")
                        .with(user(actorId.toString())))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "42"))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));
    }
}
