package com.go.go.chat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.go.go.chat.contract.ChatMessageResponse;
import com.go.go.chat.controller.ChatMessageController;
import com.go.go.chat.dto.ChatMessagePageResponse;
import com.go.go.chat.dto.ChatReadStateResponse;
import com.go.go.chat.dto.ChatReadStateUpdateRequest;
import com.go.go.chat.dto.SendChatMessageRequest;
import com.go.go.chat.dto.UpdateChatMessageRequest;
import com.go.go.chat.service.ChatMessageReactionService;
import com.go.go.chat.service.ChatMessageService;
import com.go.go.chat.service.ChatMessageService.SendMessageResult;
import com.go.go.chat.service.ChatReadStateService;
import com.go.go.common.ErrorCode;
import com.go.go.common.security.AuthenticatedAccountResolver;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.FieldValidationException;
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

class ChatMessageControllerTest {

    private final ChatMessageService chatMessageService = mock(ChatMessageService.class);
    private final ChatMessageReactionService chatMessageReactionService = mock(ChatMessageReactionService.class);
    private final ChatReadStateService chatReadStateService = mock(ChatReadStateService.class);
    private final AuthenticatedAccountResolver accountResolver = mock(AuthenticatedAccountResolver.class);

    private UUID callerId;
    private UUID roomId;
    private UUID messageId;
    private UUID clientMessageId;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ChatMessageController(
                        chatMessageService, chatMessageReactionService, chatReadStateService, accountResolver))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        callerId = UUID.randomUUID();
        roomId = UUID.randomUUID();
        messageId = UUID.randomUUID();
        clientMessageId = UUID.randomUUID();
        when(accountResolver.requireAccountId(any())).thenReturn(callerId);
    }

    @Test
    void sendMessage_returns201WhenCreatedAnd200OnRetry() throws Exception {
        ChatMessageResponse response = sampleMessage(1L, "Hello world 🚀");
        SendChatMessageRequest expectedRequest = new SendChatMessageRequest(
                clientMessageId, "Hello world 🚀");

        when(chatMessageService.sendMessage(eq(roomId), eq(callerId), eq(expectedRequest)))
                .thenReturn(new SendMessageResult(response, true))
                .thenReturn(new SendMessageResult(response, false));

        String payload = "{\"clientMessageId\":\"" + clientMessageId + "\",\"content\":\"Hello world 🚀\"}";

        mockMvc.perform(post("/api/v1/chat/rooms/{roomId}/messages", roomId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.messageId").value(messageId.toString()))
                .andExpect(jsonPath("$.data.seq").value(1))
                .andExpect(jsonPath("$.data.clientMessageId").value(clientMessageId.toString()))
                .andExpect(jsonPath("$.data.content").value("Hello world 🚀"))
                .andExpect(jsonPath("$.data.revoked").value(false));

        mockMvc.perform(post("/api/v1/chat/rooms/{roomId}/messages", roomId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.seq").value(1));
    }

    @Test
    void sendMessage_returns400WhenBeanValidationOrServiceValidationFails() throws Exception {
        mockMvc.perform(post("/api/v1/chat/rooms/{roomId}/messages", roomId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"missing id\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details.clientMessageId").exists());

        mockMvc.perform(post("/api/v1/chat/rooms/{roomId}/messages", roomId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientMessageId\":\"" + clientMessageId + "\",\"content\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details.content").exists());

        verifyNoInteractions(chatMessageService);

        when(chatMessageService.sendMessage(eq(roomId), eq(callerId), any()))
                .thenThrow(new FieldValidationException("title", "Title is not supported in direct messages"));

        mockMvc.perform(post("/api/v1/chat/rooms/{roomId}/messages", roomId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientMessageId\":\"" + clientMessageId
                                + "\",\"title\":\"Not allowed\",\"content\":\"Hi\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details.title").exists());
    }

    @Test
    void sendMessage_maps404And409Exceptions() throws Exception {
        String payload = "{\"clientMessageId\":\"" + clientMessageId + "\",\"content\":\"Hi\"}";

        when(chatMessageService.sendMessage(eq(roomId), eq(callerId), any()))
                .thenThrow(new ResourceNotFoundException("Chat room was not found"))
                .thenThrow(new BusinessConflictException(
                        ErrorCode.RESOURCE_CONFLICT,
                        "clientMessageId already belongs to another message in this room"));

        mockMvc.perform(post("/api/v1/chat/rooms/{roomId}/messages", roomId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/chat/rooms/{roomId}/messages", roomId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_CONFLICT"));
    }

    @Test
    void getMessages_forwardsCursorsAndReturnsPageResponse() throws Exception {
        ChatMessagePageResponse initialPage = new ChatMessagePageResponse(
                List.of(sampleMessage(5L, "Latest")), 5L, 5L, true);
        when(chatMessageService.getMessages(roomId, callerId, null, null, null)).thenReturn(initialPage);

        mockMvc.perform(get("/api/v1/chat/rooms/{roomId}/messages", roomId).with(user(callerId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.items[0].seq").value(5))
                .andExpect(jsonPath("$.data.nextBeforeSeq").value(5))
                .andExpect(jsonPath("$.data.lastSeqInPage").value(5))
                .andExpect(jsonPath("$.data.hasMore").value(true));

        ChatMessagePageResponse backfillPage = new ChatMessagePageResponse(
                List.of(sampleMessage(6L, "Missed")), null, 6L, false);
        when(chatMessageService.getMessages(roomId, callerId, 10L, null, 15)).thenReturn(initialPage);
        when(chatMessageService.getMessages(roomId, callerId, null, 0L, 50)).thenReturn(backfillPage);

        mockMvc.perform(get("/api/v1/chat/rooms/{roomId}/messages?beforeSeq=10&limit=15", roomId)
                        .with(user(callerId.toString())))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/chat/rooms/{roomId}/messages?afterSeq=0&limit=50", roomId)
                        .with(user(callerId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextBeforeSeq").doesNotExist())
                .andExpect(jsonPath("$.data.lastSeqInPage").value(6))
                .andExpect(jsonPath("$.data.hasMore").value(false));

        verify(chatMessageService).getMessages(roomId, callerId, 10L, null, 15);
        verify(chatMessageService).getMessages(roomId, callerId, null, 0L, 50);
    }

    @Test
    void getMessages_mapsValidationErrorsTo400() throws Exception {
        when(chatMessageService.getMessages(roomId, callerId, 10L, 5L, null))
                .thenThrow(new FieldValidationException("afterSeq", "beforeSeq and afterSeq cannot be used together"));
        when(chatMessageService.getMessages(roomId, callerId, null, null, 0))
                .thenThrow(new FieldValidationException("limit", "limit must be between 1 and 50"));
        when(chatMessageService.getMessages(roomId, callerId, null, null, 51))
                .thenThrow(new FieldValidationException("limit", "limit must be between 1 and 50"));

        mockMvc.perform(get("/api/v1/chat/rooms/{roomId}/messages?beforeSeq=10&afterSeq=5", roomId)
                        .with(user(callerId.toString())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/v1/chat/rooms/{roomId}/messages?limit=0", roomId)
                        .with(user(callerId.toString())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/v1/chat/rooms/{roomId}/messages?limit=51", roomId)
                        .with(user(callerId.toString())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    @Test
    void updateMessage_returns200AndMapsValidation403And409() throws Exception {
        ChatMessageResponse edited = new ChatMessageResponse(
                messageId,
                roomId,
                null,
                callerId,
                "Caller",
                null,
                1L,
                clientMessageId,
                "Edited text",
                null,
                false,
                Instant.parse("2026-11-30T03:10:00Z"),
                null,
                null,
                Instant.parse("2026-11-30T03:00:00Z"));
        when(chatMessageService.updateMessage(
                        eq(roomId),
                        eq(messageId),
                        eq(callerId),
                        eq(new UpdateChatMessageRequest("Edited text"))))
                .thenReturn(edited)
                .thenThrow(new MembershipForbiddenException(
                        ErrorCode.PROJECT_ACCESS_DENIED, "Only the message author can edit this message"))
                .thenThrow(new BusinessConflictException(
                        ErrorCode.MESSAGE_ALREADY_REVOKED, "Revoked messages cannot be edited"));
        when(chatMessageService.updateMessage(
                        eq(roomId),
                        eq(messageId),
                        eq(callerId),
                        eq(new UpdateChatMessageRequest("   "))))
                .thenThrow(new FieldValidationException("content", "Message content is required"));

        String payload = "{\"content\":\"Edited text\"}";

        mockMvc.perform(patch("/api/v1/chat/rooms/{roomId}/messages/{messageId}", roomId, messageId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("Edited text"))
                .andExpect(jsonPath("$.data.editedAt").exists());

        mockMvc.perform(patch("/api/v1/chat/rooms/{roomId}/messages/{messageId}", roomId, messageId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mockMvc.perform(patch("/api/v1/chat/rooms/{roomId}/messages/{messageId}", roomId, messageId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_ACCESS_DENIED"));

        mockMvc.perform(patch("/api/v1/chat/rooms/{roomId}/messages/{messageId}", roomId, messageId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("MESSAGE_ALREADY_REVOKED"));
    }

    @Test
    void revokeMessage_returns200AndMaps403And409() throws Exception {
        ChatMessageResponse revoked = new ChatMessageResponse(
                messageId,
                roomId,
                null,
                callerId,
                "Caller",
                null,
                1L,
                clientMessageId,
                null,
                null,
                true,
                null,
                Instant.parse("2026-11-30T03:20:00Z"),
                callerId,
                Instant.parse("2026-11-30T03:00:00Z"));
        when(chatMessageService.revokeMessage(roomId, messageId, callerId))
                .thenReturn(revoked)
                .thenThrow(new MembershipForbiddenException(
                        ErrorCode.PROJECT_ACCESS_DENIED, "Cannot revoke another user's direct message"))
                .thenThrow(new BusinessConflictException(
                        ErrorCode.MESSAGE_ALREADY_REVOKED, "Message has already been revoked"));

        mockMvc.perform(delete("/api/v1/chat/rooms/{roomId}/messages/{messageId}", roomId, messageId)
                        .with(user(callerId.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revoked").value(true))
                .andExpect(jsonPath("$.data.content").doesNotExist());

        mockMvc.perform(delete("/api/v1/chat/rooms/{roomId}/messages/{messageId}", roomId, messageId)
                        .with(user(callerId.toString())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_ACCESS_DENIED"));

        mockMvc.perform(delete("/api/v1/chat/rooms/{roomId}/messages/{messageId}", roomId, messageId)
                        .with(user(callerId.toString())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("MESSAGE_ALREADY_REVOKED"));
    }

    @Test
    void updateReadState_returns200AndRejectsNegativeOrNullLastReadSeq() throws Exception {
        when(chatReadStateService.updateReadState(roomId, callerId, new ChatReadStateUpdateRequest(3L)))
                .thenReturn(new ChatReadStateResponse(roomId, 3L, 5L, 2L));

        mockMvc.perform(put("/api/v1/chat/rooms/{roomId}/read-state", roomId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lastReadSeq\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roomId").value(roomId.toString()))
                .andExpect(jsonPath("$.data.lastReadSeq").value(3))
                .andExpect(jsonPath("$.data.roomLastSeq").value(5))
                .andExpect(jsonPath("$.data.unreadCount").value(2));

        mockMvc.perform(put("/api/v1/chat/rooms/{roomId}/read-state", roomId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lastReadSeq\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mockMvc.perform(put("/api/v1/chat/rooms/{roomId}/read-state", roomId)
                        .with(user(callerId.toString()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    private ChatMessageResponse sampleMessage(long seq, String content) {
        return new ChatMessageResponse(
                messageId,
                roomId,
                null,
                callerId,
                "Caller",
                null,
                seq,
                clientMessageId,
                content,
                null,
                false,
                null,
                null,
                null,
                Instant.parse("2026-11-30T03:00:00Z"));
    }
}
