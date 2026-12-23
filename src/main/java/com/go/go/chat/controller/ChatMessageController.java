package com.go.go.chat.controller;

import com.go.go.chat.contract.ChatMessageResponse;
import com.go.go.chat.dto.ChatHideMessageResponse;
import com.go.go.chat.dto.ChatMessagePageResponse;
import com.go.go.chat.dto.ChatMessageReactionResponse;
import com.go.go.chat.dto.ChatReadStateResponse;
import com.go.go.chat.dto.ChatReadStateUpdateRequest;
import com.go.go.chat.dto.ChatSharedLinkResponse;
import com.go.go.chat.dto.PutChatMessageReactionRequest;
import com.go.go.chat.dto.SendChatMessageRequest;
import com.go.go.chat.dto.UpdateChatMessageRequest;
import com.go.go.chat.service.ChatMessageReactionService;
import com.go.go.chat.service.ChatMessageService;
import com.go.go.chat.service.ChatMessageService.SendMessageResult;
import com.go.go.chat.service.ChatReadStateService;
import com.go.go.common.ApiResponse;
import com.go.go.common.ErrorResponse;
import com.go.go.common.security.AuthenticatedAccountResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for sending, reading, editing, revoking messages and updating read state in a room. */
@RestController
@RequestMapping("/api/v1/chat/rooms/{roomId}")
@RequiredArgsConstructor
@Tag(name = "Chat Messages", description = "Send, load, edit, revoke messages and manage room read state")
@SecurityRequirement(name = "bearerAuth")
public class ChatMessageController {

    private final ChatMessageService chatMessageService;
    private final ChatMessageReactionService chatMessageReactionService;
    private final ChatReadStateService chatReadStateService;
    private final AuthenticatedAccountResolver authenticatedAccountResolver;

    @PostMapping("/messages")
    @Operation(
            summary = "Send a chat message",
            description =
                    "Creates a new message with an atomic room sequence (201) or returns the existing message when retried with the same clientMessageId (200).")
    public ResponseEntity<ApiResponse<ChatMessageResponse>> sendMessage(
            @PathVariable UUID roomId,
            @Valid @RequestBody SendChatMessageRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        SendMessageResult result = chatMessageService.sendMessage(roomId, callerAccountId, request);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(ApiResponse.ok(result.message()));
    }

    @GetMapping("/messages")
    @Operation(
            summary = "Load message history or reconnect backfill",
            description =
                    "Loads the latest messages or older history (beforeSeq), or fetches missed messages in ascending seq order (afterSeq).")
    public ResponseEntity<ApiResponse<ChatMessagePageResponse>> getMessages(
            @PathVariable UUID roomId,
            @RequestParam(required = false) Long beforeSeq,
            @RequestParam(required = false) Long afterSeq,
            @RequestParam(required = false) Integer limit,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatMessageService.getMessages(roomId, callerAccountId, beforeSeq, afterSeq, limit)));
    }

    @GetMapping("/messages/search")
    @Operation(
            summary = "Search active messages in a room",
            description =
                    "Searches non-revoked messages matching query q and/or optional sender/date filters within the caller's visibleFromSeq watermark.")
    public ResponseEntity<ApiResponse<List<ChatMessageResponse>>> searchMessages(
            @PathVariable UUID roomId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) UUID senderAccountId,
            @RequestParam(required = false) java.time.Instant from,
            @RequestParam(required = false) java.time.Instant to,
            @RequestParam(required = false) Integer limit,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatMessageService.searchMessages(roomId, callerAccountId, q, senderAccountId, from, to, limit)));
    }

    @GetMapping("/messages/links")
    @Operation(
            summary = "List shared links in a room",
            description =
                    "Extracts HTTP/HTTPS URLs from non-revoked messages visible to the caller in descending seq order.")
    public ResponseEntity<ApiResponse<List<ChatSharedLinkResponse>>> listSharedLinks(
            @PathVariable UUID roomId,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Long beforeSeq,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatMessageService.listSharedLinks(roomId, callerAccountId, limit, beforeSeq)));
    }

    @GetMapping("/messages/pinned")
    @Operation(
            summary = "List pinned messages in a room",
            description =
                    "Lists non-revoked pinned messages visible to the caller ordered by pinnedAt descending (max 5).")
    public ResponseEntity<ApiResponse<List<ChatMessageResponse>>> listPinnedMessages(
            @PathVariable UUID roomId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatMessageService.listPinnedMessages(roomId, callerAccountId)));
    }

    @PostMapping("/messages/{messageId}/pin")
    @Operation(
            summary = "Pin a message in a room",
            description =
                    "Pins an active message in the room (max 5 pinned messages per room) and broadcasts MESSAGE_PINNED.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "200",
                description = "Message pinned"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "404",
                description = "Room or message was not found",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "409",
                description = "Room/project is archived, message is revoked, or pin limit (5) was reached",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ChatMessageResponse>> pinMessage(
            @PathVariable UUID roomId,
            @PathVariable UUID messageId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatMessageService.pinMessage(roomId, messageId, callerAccountId)));
    }

    @DeleteMapping("/messages/{messageId}/pin")
    @Operation(
            summary = "Unpin a message in a room",
            description = "Unpins a message in the room and broadcasts MESSAGE_UNPINNED.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "200",
                description = "Message unpinned"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "404",
                description = "Room or message was not found",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "409",
                description = "Room or project is archived",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ChatMessageResponse>> unpinMessage(
            @PathVariable UUID roomId,
            @PathVariable UUID messageId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatMessageService.unpinMessage(roomId, messageId, callerAccountId)));
    }

    @PatchMapping("/messages/{messageId}")
    @Operation(
            summary = "Edit a message",
            description = "Updates the content of an active message authored by the caller.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "200",
                description = "Message updated"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "400",
                description = "Updated content failed validation",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "403",
                description = "Caller is not allowed to edit this message",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "404",
                description = "Room or message was not found",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "409",
                description = "Revoked messages cannot be edited",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ChatMessageResponse>> updateMessage(
            @PathVariable UUID roomId,
            @PathVariable UUID messageId,
            @Valid @RequestBody UpdateChatMessageRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatMessageService.updateMessage(roomId, messageId, callerAccountId, request)));
    }

    @DeleteMapping("/messages/{messageId}")
    @Operation(
            summary = "Revoke a message for all participants",
            description = "Soft-revokes a message while keeping its seq intact and masks its content.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "200",
                description = "Message revoked"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "403",
                description = "Caller is not allowed to revoke this message",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "404",
                description = "Room or message was not found",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "409",
                description = "Message has already been revoked",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ChatMessageResponse>> revokeMessage(
            @PathVariable UUID roomId,
            @PathVariable UUID messageId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatMessageService.revokeMessage(roomId, messageId, callerAccountId)));
    }

    @PostMapping("/messages/{messageId}/hide")
    @Operation(
            summary = "Hide a message for the caller only",
            description =
                    "Hides a non-system message strictly from the caller's view while keeping it intact for other participants.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "200",
                description = "Message hidden for caller"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "404",
                description = "Room or message was not found",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "409",
                description = "System messages cannot be hidden",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ChatHideMessageResponse>> hideMessageForMe(
            @PathVariable UUID roomId,
            @PathVariable UUID messageId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatMessageService.hideMessageForMe(roomId, messageId, callerAccountId)));
    }

    @PutMapping("/messages/{messageId}/reactions")
    @Operation(
            summary = "Put or change a message reaction",
            description = "Adds or switches the caller's single reaction on an active message.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "200",
                description = "Reaction saved"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "400",
                description = "Invalid reactionType",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "404",
                description = "Room or message was not found",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "409",
                description = "Revoked messages cannot be reacted to",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ChatMessageReactionResponse>> putMessageReaction(
            @PathVariable UUID roomId,
            @PathVariable UUID messageId,
            @Valid @RequestBody PutChatMessageReactionRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatMessageReactionService.putReaction(roomId, messageId, callerAccountId, request)));
    }

    @DeleteMapping("/messages/{messageId}/reactions")
    @Operation(
            summary = "Remove a message reaction",
            description = "Removes the caller's reaction from an active message if present.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "200",
                description = "Reaction removed"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "404",
                description = "Room or message was not found",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "409",
                description = "Revoked messages cannot be modified",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ChatMessageReactionResponse>> removeMessageReaction(
            @PathVariable UUID roomId,
            @PathVariable UUID messageId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatMessageReactionService.removeReaction(roomId, messageId, callerAccountId)));
    }

    @PutMapping("/read-state")
    @Operation(
            summary = "Update room read watermark",
            description = "Monotonically advances the caller's lastReadSeq up to the room's current lastSeq.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "200",
                description = "Read state updated"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "400",
                description = "Invalid lastReadSeq parameter",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "404",
                description = "Room does not exist or caller is not an active member",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ChatReadStateResponse>> updateReadState(
            @PathVariable UUID roomId,
            @Valid @RequestBody ChatReadStateUpdateRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatReadStateService.updateReadState(roomId, callerAccountId, request)));
    }
}
