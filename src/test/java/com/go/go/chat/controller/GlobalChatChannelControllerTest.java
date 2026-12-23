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

class GlobalChatChannelControllerTest {

    private final ChatChannelService chatChannelService = mock(ChatChannelService.class);
    private final AuthenticatedAccountResolver accountResolver = mock(AuthenticatedAccountResolver.class);

    private UUID channelId;
    private UUID actorId;
    private UUID targetAccountId;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new GlobalChatChannelController(chatChannelService, accountResolver))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        channelId = UUID.randomUUID();
        actorId = UUID.randomUUID();
        targetAccountId = UUID.randomUUID();
        when(accountResolver.requireAccountId(any())).thenReturn(actorId);
    }

    @Test
    void createGlobalChannelReturns201WhenNewAnd200OnRetry() throws Exception {
        ChatChannelDetailResponse detail = sampleGlobalDetail(null);
        when(chatChannelService.createGlobalChannel(eq(actorId), eq("global-idem-1"), any()))
                .thenReturn(new ChannelCreateResult(detail, true))
                .thenReturn(new ChannelCreateResult(detail, false));

        String payload = """
                {"name":"go-community","description":"Global channel","memberAccountIds":[]}
                """;

        mockMvc.perform(post("/api/v1/chat/channels")
                        .header("Idempotency-Key", "global-idem-1")
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.roomId").value(channelId.toString()))
                .andExpect(jsonPath("$.data.projectId").isEmpty());

        mockMvc.perform(post("/api/v1/chat/channels")
                        .header("Idempotency-Key", "global-idem-1")
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roomId").value(channelId.toString()));

        verify(chatChannelService, org.mockito.Mockito.times(2))
                .createGlobalChannel(
                        eq(actorId),
                        eq("global-idem-1"),
                        eq(new ChatChannelCreateRequest("go-community", "Global channel", List.of())));
    }

    @Test
    void createGlobalChannelRejectsBlankNameWith400() throws Exception {
        mockMvc.perform(post("/api/v1/chat/channels")
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        verifyNoInteractions(chatChannelService);
    }

    @Test
    void listDetailMembershipAndArchiveEndpointsReturnExpectedResponses() throws Exception {
        ChatRoomSummaryResponse summary = new ChatRoomSummaryResponse(
                channelId, "CHANNEL", null, false, "go-community", 0L, 0L, 0L, false, Instant.now(), null);
        ChatRoomMemberResponse member = new ChatRoomMemberResponse(
                UUID.randomUUID(), channelId, targetAccountId, "Peer", null, "MEMBER", null,
                "ACTIVE", actorId, null, 0L, Instant.now());

        when(chatChannelService.listGlobalChannels(actorId, false, 0, 20))
                .thenReturn(new ChatRoomPageResponse<>(List.of(summary), 0, 20, 1L, 1, true, true));
        when(chatChannelService.getGlobalChannelDetail(channelId, actorId))
                .thenReturn(sampleGlobalDetail(null));
        when(chatChannelService.addGlobalChannelMember(
                        eq(channelId), eq(actorId), eq(new ChatRoomAddMemberRequest(targetAccountId))))
                .thenReturn(member);
        when(chatChannelService.archiveGlobalChannel(channelId, actorId))
                .thenReturn(sampleGlobalDetail(Instant.now()));
        when(chatChannelService.unarchiveGlobalChannel(channelId, actorId))
                .thenReturn(sampleGlobalDetail(null));

        mockMvc.perform(get("/api/v1/chat/channels")
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].roomId").value(channelId.toString()))
                .andExpect(jsonPath("$.data.items[0].projectId").isEmpty());

        mockMvc.perform(get("/api/v1/chat/channels/{channelId}", channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("go-community"));

        mockMvc.perform(post("/api/v1/chat/channels/{channelId}/members", channelId)
                        .with(user(actorId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"" + targetAccountId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.accountId").value(targetAccountId.toString()));

        mockMvc.perform(delete("/api/v1/chat/channels/{channelId}/members/{accountId}", channelId, targetAccountId)
                        .with(user(actorId.toString())))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/chat/channels/{channelId}/archive", channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.archivedAt").isNotEmpty());

        mockMvc.perform(delete("/api/v1/chat/channels/{channelId}/archive", channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.archivedAt").isEmpty());
    }

    @Test
    void mapsNonAdminForbiddenAndMissingChannelNotFound() throws Exception {
        when(chatChannelService.archiveGlobalChannel(channelId, actorId))
                .thenThrow(new MembershipForbiddenException(
                        ErrorCode.PROJECT_ACCESS_DENIED, "Only channel ADMIN can archive global channel"));
        when(chatChannelService.getGlobalChannelDetail(channelId, actorId))
                .thenThrow(new ResourceNotFoundException("Global channel was not found"));

        mockMvc.perform(post("/api/v1/chat/channels/{channelId}/archive", channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_ACCESS_DENIED"));

        mockMvc.perform(get("/api/v1/chat/channels/{channelId}", channelId)
                        .with(user(actorId.toString())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
    }

    private ChatChannelDetailResponse sampleGlobalDetail(Instant archivedAt) {
        return new ChatChannelDetailResponse(
                channelId,
                "CHANNEL",
                null,
                false,
                "go-community",
                "Global channel",
                false,
                archivedAt,
                archivedAt != null ? actorId : null,
                actorId,
                Instant.now(),
                List.of());
    }
}
