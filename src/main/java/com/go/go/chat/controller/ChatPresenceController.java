package com.go.go.chat.controller;

import com.go.go.chat.dto.ChatAccountPresenceResponse;
import com.go.go.chat.dto.ChatMyPresenceSettingsResponse;
import com.go.go.chat.dto.ChatPresenceHeartbeatRequest;
import com.go.go.chat.dto.UpdateChatPresenceSettingsRequest;
import com.go.go.chat.service.ChatPresenceService;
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
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated REST endpoints for querying visible account Presence, privacy toggle, and REST heartbeats. */
@RestController
@RequestMapping("/api/v1/chat/presence")
@RequiredArgsConstructor
@Tag(name = "Chat Presence", description = "Account Online/Offline, Last Seen, Heartbeat, and Presence privacy settings")
@SecurityRequirement(name = "bearerAuth")
public class ChatPresenceController {

    private static final String DEFAULT_REST_DEVICE_ID = "rest-default";

    private final ChatPresenceService chatPresenceService;
    private final AuthenticatedAccountResolver authenticatedAccountResolver;

    @GetMapping
    @Operation(
            summary = "Get visible account Presence",
            description = "Returns Online/Offline/Unavailable status and Last Seen only for accounts sharing an active Project or Group.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Visible Presence list loaded"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(
                responseCode = "401",
                description = "Caller is unauthenticated or disabled",
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<ChatAccountPresenceResponse>>> getVisiblePresence(
            @RequestParam(required = false) List<UUID> accountIds,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(chatPresenceService.getVisiblePresence(callerAccountId, accountIds)));
    }

    @GetMapping("/me")
    @Operation(
            summary = "Get my Presence settings",
            description = "Returns the caller's Presence privacy preference, Last Seen timestamp, and active session count.")
    public ResponseEntity<ApiResponse<ChatMyPresenceSettingsResponse>> getMyPresenceSettings(
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(chatPresenceService.getMyPresenceSettings(callerAccountId)));
    }

    @PutMapping("/me")
    @Operation(
            summary = "Update my Presence visibility",
            description = "Enables or disables hiding the caller's Online and Last Seen status from others.")
    public ResponseEntity<ApiResponse<ChatMyPresenceSettingsResponse>> updateMyPresenceSettings(
            @Valid @RequestBody UpdateChatPresenceSettingsRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatPresenceService.updateMyPresenceSettings(callerAccountId, request.hidden())));
    }

    @PostMapping("/heartbeat")
    @Operation(
            summary = "Send Presence heartbeat over REST",
            description = "Renews TTL for the caller's device session when WebSocket STOMP is unavailable.")
    public ResponseEntity<ApiResponse<ChatMyPresenceSettingsResponse>> sendHeartbeat(
            @RequestBody(required = false) ChatPresenceHeartbeatRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        String deviceId = (request != null && request.deviceId() != null && !request.deviceId().isBlank())
                ? request.deviceId().trim()
                : DEFAULT_REST_DEVICE_ID;
        chatPresenceService.handleHeartbeat(callerAccountId, "rest:" + deviceId);
        return ResponseEntity.ok(ApiResponse.ok(chatPresenceService.getMyPresenceSettings(callerAccountId)));
    }
}
