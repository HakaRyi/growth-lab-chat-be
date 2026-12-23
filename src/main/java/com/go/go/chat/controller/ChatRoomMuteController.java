package com.go.go.chat.controller;

import com.go.go.chat.dto.ChatRoomMuteRequest;
import com.go.go.chat.dto.ChatRoomMuteResponse;
import com.go.go.chat.service.ChatRoomMuteService;
import com.go.go.common.ApiResponse;
import com.go.go.common.security.AuthenticatedAccountResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for per-room notification mute preferences across DM, Group, and Channel. */
@RestController
@RequestMapping("/api/v1/chat/rooms/{roomId}/mute")
@RequiredArgsConstructor
@Tag(name = "Chat Room Mute", description = "Mute or unmute notifications for a chat room or channel")
@SecurityRequirement(name = "bearerAuth")
public class ChatRoomMuteController {

    private final ChatRoomMuteService chatRoomMuteService;
    private final AuthenticatedAccountResolver authenticatedAccountResolver;

    @PutMapping
    @Operation(
            summary = "Update room mute preference",
            description = "Updates whether notifications for this room are muted for the authenticated caller.")
    public ResponseEntity<ApiResponse<ChatRoomMuteResponse>> updateRoomMute(
            @PathVariable UUID roomId,
            @Valid @RequestBody ChatRoomMuteRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatRoomMuteService.updateRoomMute(roomId, callerAccountId, Boolean.TRUE.equals(request.muted()))));
    }
}
