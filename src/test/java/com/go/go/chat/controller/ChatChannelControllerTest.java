package com.go.go.chat.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.go.go.chat.contract.ChatRoomSummaryResponse;
import com.go.go.chat.dto.ChatChannelCreateRequest;
import com.go.go.chat.dto.ChatChannelDetailResponse;
import com.go.go.chat.dto.ChatRoomAddMemberRequest;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.service.ChatChannelService;
import com.go.go.chat.service.ChatChannelService.ChannelCreateResult;
import com.go.go.common.ErrorCode;
import com.go.go.common.security.AuthenticatedAccountResolver;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.GlobalExceptionHandler;
import com.go.go.exception.MembershipForbiddenException;
import com.go.go.exception.ResourceNotFoundException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ChatChannelControllerTest {

    private final ChatChannelService chatChannelService = mock(ChatChannelService.class);
    private final AuthenticatedAccountResolver accountResolver = mock(AuthenticatedAccountResolver.class);

    private UUID projectId;
    private UUID channelId;
    private UUID actorId;
    private UUID targetAccountId;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new ProjectChatChannelController(chatChannelService, accountResolver))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        projectId = UUID.randomUUID();
        channelId = UUID.randomUUID();
        actorId = UUID.randomUUID();
        targetAccountId = UUID.randomUUID();
        when(accountResolver.requireAccountId(any())).thenReturn(actorId);
    }

    @Test
    void createChannelReturns201WhenNewAnd200OnIdempotentRetry() throws Exception {
        ChatChannelDetailResponse detail = sampleDetail(false, null);
        when(chatChannelService.createProjectChannel(eq(projectId), eq(actorId), eq("idem-1"), any()))
                .thenReturn(new ChannelCreateResult(detail, true))
                .thenReturn(new ChannelCreateResult(detail, false));

        String payload = """
                {"name":"backend-announcements","description":"API updates","memberAccountIds":[]}
                """;

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels", projectId)
                        .header("Idempotency-Key", "idem-1")
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").value(channelId.toString()))
                .andExpect(jsonPath("$.data.projectId").value(projectId.toString()));

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels", projectId)
                        .header("Idempotency-Key", "idem-1")
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roomId").value(channelId.toString()));

        verify(chatChannelService, org.mockito.Mockito.times(2))
                .createProjectChannel(
                        eq(projectId),
                        eq(actorId),
                        eq("idem-1"),
                        eq(new ChatChannelCreateRequest("backend-announcements", "API updates", List.of())));
    }

    @Test
    void createChannelRejectsBlankNameWith400ValidationFailed() throws Exception {
        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels", projectId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        verifyNoInteractions(chatChannelService);
    }

    @Test
    void listAndDetailReturn200WithProjectScope() throws Exception {
        ChatRoomSummaryResponse summary = new ChatRoomSummaryResponse(
                channelId, "CHANNEL", projectId, true, "General", 0L, 0L, 0L, false, Instant.now(), null);
        when(chatChannelService.listProjectChannels(projectId, actorId, false, 0, 20))
                .thenReturn(new ChatRoomPageResponse<>(List.of(summary), 0, 20, 1L, 1, true, true));
        when(chatChannelService.getProjectChannelDetail(projectId, channelId, actorId))
                .thenReturn(sampleDetail(true, null));

        mockMvc.perform(get("/api/v1/projects/{projectId}/chat-channels", projectId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].roomId").value(channelId.toString()))
                .andExpect(jsonPath("$.data.items[0].defaultChannel").value(true));

        mockMvc.perform(get("/api/v1/projects/{projectId}/chat-channels/{channelId}", projectId, channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roomId").value(channelId.toString()));
    }

    @Test
    void membershipAndArchiveEndpointsReturnExpectedStatusesAndErrorResponses() throws Exception {
        ChatRoomMemberResponse member = new ChatRoomMemberResponse(
                UUID.randomUUID(), channelId, targetAccountId, "Member", null, "MEMBER", "MEMBER",
                "ACTIVE", actorId, null, 0L, Instant.now());
        when(chatChannelService.addProjectChannelMember(
                        eq(projectId), eq(channelId), eq(actorId), eq(new ChatRoomAddMemberRequest(targetAccountId))))
                .thenReturn(member);
        when(chatChannelService.archiveProjectChannel(projectId, channelId, actorId))
                .thenReturn(sampleDetail(false, Instant.now()));
        when(chatChannelService.unarchiveProjectChannel(projectId, channelId, actorId))
                .thenThrow(new BusinessConflictException(ErrorCode.PROJECT_ARCHIVED, "Archived projects are read-only"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels/{channelId}/members", projectId, channelId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"" + targetAccountId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.accountId").value(targetAccountId.toString()));

        mockMvc.perform(delete(
                        "/api/v1/projects/{projectId}/chat-channels/{channelId}/members/{accountId}",
                        projectId, channelId, targetAccountId)
                        .with(user(actorId.toString())))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels/{channelId}/archive", projectId, channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.archivedAt").isNotEmpty());

        mockMvc.perform(delete("/api/v1/projects/{projectId}/chat-channels/{channelId}/archive", projectId, channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_ARCHIVED"));
    }

    @Test
    void mapsForbiddenAndNotFoundToStandardErrorResponses() throws Exception {
        when(chatChannelService.archiveProjectChannel(projectId, channelId, actorId))
                .thenThrow(new MembershipForbiddenException(
                        ErrorCode.PROJECT_ACCESS_DENIED, "Only project OWNER can archive channels"));
        when(chatChannelService.getProjectChannelDetail(projectId, channelId, actorId))
                .thenThrow(new ResourceNotFoundException("Channel was not found"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/chat-channels/{channelId}/archive", projectId, channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_ACCESS_DENIED"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/chat-channels/{channelId}", projectId, channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
    }

    private ChatChannelDetailResponse sampleDetail(boolean isDefault, Instant archivedAt) {
        return new ChatChannelDetailResponse(
                channelId,
                "CHANNEL",
                projectId,
                isDefault,
                "backend-announcements",
                "API updates",
                false,
                archivedAt,
                archivedAt != null ? actorId : null,
                actorId,
                Instant.now(),
                List.of());
    }
}
