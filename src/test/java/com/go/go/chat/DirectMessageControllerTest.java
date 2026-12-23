package com.go.go.chat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.controller.DirectMessageController;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.dto.DirectMessageOpenRequest;
import com.go.go.chat.dto.DirectMessageRoomResponse;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.service.DirectMessageService;
import com.go.go.chat.service.DirectMessageService.OpenDirectMessageResult;
import com.go.go.common.ErrorCode;
import com.go.go.common.security.AuthenticatedAccountResolver;
import com.go.go.exception.FieldValidationException;
import com.go.go.exception.GlobalExceptionHandler;
import com.go.go.exception.ResourceNotFoundException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

class DirectMessageControllerTest {

    private final DirectMessageService directMessageService = mock(DirectMessageService.class);
    private final AuthenticatedAccountResolver accountResolver = mock(AuthenticatedAccountResolver.class);

    private UUID callerId;
    private UUID targetId;
    private UUID roomId;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new DirectMessageController(directMessageService, accountResolver))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        callerId = UUID.randomUUID();
        targetId = UUID.randomUUID();
        roomId = UUID.randomUUID();
        when(accountResolver.requireAccountId(any())).thenReturn(callerId);
    }

    @Test
    void openOrCreateDirectMessage_returns201WhenCreated() throws Exception {
        DirectMessageRoomResponse room = sampleRoom(false, targetId, "peer@example.test");
        when(directMessageService.openOrCreateDirectMessage(
                        eq(callerId), eq(new DirectMessageOpenRequest(targetId))))
                .thenReturn(new OpenDirectMessageResult(room, true));

        mockMvc.perform(post("/api/v1/chat/direct-messages")
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetAccountId\":\"" + targetId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").value(roomId.toString()))
                .andExpect(jsonPath("$.data.roomType").value("DM"))
                .andExpect(jsonPath("$.data.isSelfChat").value(false))
                .andExpect(jsonPath("$.data.peerAccount.accountId").value(targetId.toString()));
    }

    @Test
    void openOrCreateDirectMessage_returns200WhenAlreadyExists() throws Exception {
        DirectMessageRoomResponse room = sampleRoom(false, targetId, "peer@example.test");
        when(directMessageService.openOrCreateDirectMessage(
                        eq(callerId), eq(new DirectMessageOpenRequest(targetId))))
                .thenReturn(new OpenDirectMessageResult(room, false));

        mockMvc.perform(post("/api/v1/chat/direct-messages")
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetAccountId\":\"" + targetId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").value(roomId.toString()));
    }

    @Test
    void openOrCreateDirectMessage_supportsSelfChatWithEmptyBodyOrNullTarget() throws Exception {
        DirectMessageRoomResponse selfRoom = sampleRoom(true, callerId, "self@example.test");
        when(directMessageService.openOrCreateDirectMessage(eq(callerId), any()))
                .thenReturn(new OpenDirectMessageResult(selfRoom, true));

        mockMvc.perform(post("/api/v1/chat/direct-messages").with(user(callerId.toString())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.isSelfChat").value(true))
                .andExpect(jsonPath("$.data.peerAccount.accountId").value(callerId.toString()));

        mockMvc.perform(post("/api/v1/chat/direct-messages")
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetAccountId\":null}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.isSelfChat").value(true));

        verify(directMessageService).openOrCreateDirectMessage(callerId, null);
        verify(directMessageService).openOrCreateDirectMessage(callerId, new DirectMessageOpenRequest(null));
    }

    @Test
    void openOrCreateDirectMessage_mapsAccountNotFoundTo404() throws Exception {
        when(directMessageService.openOrCreateDirectMessage(eq(callerId), any()))
                .thenThrow(new ResourceNotFoundException(
                        ErrorCode.ACCOUNT_NOT_FOUND, "Target account was not found"));

        mockMvc.perform(post("/api/v1/chat/direct-messages")
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetAccountId\":\"" + targetId + "\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void openOrCreateDirectMessage_mapsUnauthenticatedOrDisabledCallerTo401() throws Exception {
        when(accountResolver.requireAccountId(any()))
                .thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required"));

        mockMvc.perform(post("/api/v1/chat/direct-messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetAccountId\":\"" + targetId + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorCode").value("UNAUTHENTICATED"));
    }

    @Test
    void listDirectMessages_usesDefaultPaginationAndReturnsPageEnvelope() throws Exception {
        DirectMessageRoomResponse room = sampleRoom(false, targetId, "peer@example.test");
        ChatRoomPageResponse<DirectMessageRoomResponse> page = new ChatRoomPageResponse<>(
                List.of(room), 0, 20, 1L, 1, true, true);
        when(directMessageService.listDirectMessages(callerId, 0, 20)).thenReturn(page);

        mockMvc.perform(get("/api/v1/chat/direct-messages").with(user(callerId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.items[0].roomId").value(roomId.toString()))
                .andExpect(jsonPath("$.data.items[0].peerLastReadSeq").value(0))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.first").value(true))
                .andExpect(jsonPath("$.data.last").value(true));

        verify(directMessageService).listDirectMessages(callerId, 0, 20);
    }

    @Test
    void listDirectMessages_forwardsCustomPageAndSizeAndMapsValidationErrorsTo400() throws Exception {
        ChatRoomPageResponse<DirectMessageRoomResponse> empty = new ChatRoomPageResponse<>(
                List.of(), 1, 10, 0L, 0, false, true);
        when(directMessageService.listDirectMessages(callerId, 1, 10)).thenReturn(empty);

        mockMvc.perform(get("/api/v1/chat/direct-messages?page=1&size=10")
                        .with(user(callerId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10));

        when(directMessageService.listDirectMessages(callerId, 0, 0))
                .thenThrow(new FieldValidationException("size", "size must be between 1 and 50"));
        when(directMessageService.listDirectMessages(callerId, 0, 51))
                .thenThrow(new FieldValidationException("size", "size must be between 1 and 50"));

        mockMvc.perform(get("/api/v1/chat/direct-messages?size=0").with(user(callerId.toString())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details.size").exists());

        mockMvc.perform(get("/api/v1/chat/direct-messages?size=51").with(user(callerId.toString())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    @Test
    void searchDirectMessageTargets_returnsEnabledAccountsAndValidatesLimit() throws Exception {
        AccountSummary candidate = new AccountSummary(targetId, "Nhat Tien", "tien@example.test", null, true);
        when(directMessageService.searchDirectMessageTargets(callerId, "tien", 15))
                .thenReturn(List.of(candidate));

        mockMvc.perform(get("/api/v1/chat/direct-messages/candidates?query=tien&limit=15")
                        .with(user(callerId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].accountId").value(targetId.toString()))
                .andExpect(jsonPath("$.data[0].displayName").value("Nhat Tien"))
                .andExpect(jsonPath("$.data[0].email").value("tien@example.test"));

        when(directMessageService.searchDirectMessageTargets(callerId, "", 21))
                .thenThrow(new FieldValidationException("limit", "limit must be between 1 and 20"));

        mockMvc.perform(get("/api/v1/chat/direct-messages/candidates?limit=21")
                        .with(user(callerId.toString())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    private DirectMessageRoomResponse sampleRoom(boolean isSelfChat, UUID peerId, String email) {
        Instant now = Instant.parse("2026-11-30T02:00:00Z");
        return new DirectMessageRoomResponse(
                roomId,
                "DM",
                isSelfChat,
                ChatRoomDocument.buildDirectKey(callerId, peerId),
                new AccountSummary(peerId, "User", email, null, true),
                0L,
                0L,
                0L,
                0L,
                now,
                now,
                null);
    }
}
