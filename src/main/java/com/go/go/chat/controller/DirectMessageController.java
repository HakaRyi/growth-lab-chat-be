package com.go.go.chat.controller;

import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.dto.DirectMessageOpenRequest;
import com.go.go.chat.dto.DirectMessageRoomResponse;
import com.go.go.chat.service.DirectMessageService;
import com.go.go.chat.service.DirectMessageService.OpenDirectMessageResult;
import com.go.go.common.ApiResponse;
import com.go.go.common.ErrorResponse;
import com.go.go.common.security.AuthenticatedAccountResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for opening or creating 1:1 direct message and self-chat rooms. */
@RestController
@RequestMapping("/api/v1/chat/direct-messages")
@RequiredArgsConstructor
@Tag(name = "Chat Direct Messages", description = "Open and manage 1:1 direct messages and self-chat rooms")
@SecurityRequirement(name = "bearerAuth")
public class DirectMessageController {

    private final DirectMessageService directMessageService;
    private final AuthenticatedAccountResolver authenticatedAccountResolver;

    @PostMapping
    @Operation(
            summary = "Open or create a 1:1 DM or Self-Chat room",
            description =
                    "Returns the existing DM room (200) or creates a new room atomically (201). Omit targetAccountId or pass the caller's own ID for Self-Chat.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "201",
                description = "New DM or Self-Chat room created"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "200",
                description = "Existing DM or Self-Chat room returned"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "404",
                description = "Target account does not exist or is disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<DirectMessageRoomResponse>> openOrCreateDirectMessage(
            @RequestBody(required = false) DirectMessageOpenRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        OpenDirectMessageResult result = directMessageService.openOrCreateDirectMessage(callerAccountId, request);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(ApiResponse.ok(result.room()));
    }

    @GetMapping
    @Operation(
            summary = "List active 1:1 DM and Self-Chat rooms",
            description =
                    "Returns the caller's DM and Self-Chat inbox ordered by most recent activity (updatedAt DESC) with unread counts.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "200",
                description = "Paginated DM and Self-Chat inbox returned"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "400",
                description = "Invalid pagination parameters (page < 0 or size outside 1..50)",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ChatRoomPageResponse<DirectMessageRoomResponse>>> listDirectMessages(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                directMessageService.listDirectMessages(callerAccountId, page, size)));
    }

    @GetMapping("/candidates")
    @Operation(
            summary = "Search enabled accounts for 1:1 DM",
            description =
                    "Searches enabled accounts across the entire system by display name or email, excluding the caller.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "200",
                description = "Matching enabled accounts returned"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "400",
                description = "Invalid limit parameter (outside 1..20)",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<AccountSummary>>> searchDirectMessageTargets(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "20") int limit,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                directMessageService.searchDirectMessageTargets(callerAccountId, query, limit)));
    }
}
