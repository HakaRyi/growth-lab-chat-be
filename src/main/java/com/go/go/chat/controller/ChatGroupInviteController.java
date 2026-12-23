package com.go.go.chat.controller;

import com.go.go.chat.dto.ChatGroupInvitePreviewResponse;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.service.ChatGroupInviteService;
import com.go.go.common.ApiResponse;
import com.go.go.common.security.AuthenticatedAccountResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for previewing and redeeming tokenized Group Chat Invitation Links
 * across both Project Groups and Global/Standalone Groups ({@code GOP-50 / US-CHAT-V2-12}).
 */
@RestController
@RequestMapping("/api/v1/chat/group-invites")
@RequiredArgsConstructor
@Tag(name = "Chat Group Invites", description = "Preview and join Group Chats using tokenized invitation links")
@SecurityRequirement(name = "bearerAuth")
public class ChatGroupInviteController {

    private final ChatGroupInviteService groupInviteService;
    private final AuthenticatedAccountResolver accountResolver;

    @GetMapping("/{token}/preview")
    @Operation(summary = "Preview a Group Chat from a tokenized invitation link")
    public ResponseEntity<ApiResponse<ChatGroupInvitePreviewResponse>> previewInvite(
            @PathVariable String token, Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(groupInviteService.previewInviteByToken(token, actorId)));
    }

    @PostMapping("/{token}/join")
    @Operation(summary = "Join a Group Chat via a tokenized invitation link")
    public ResponseEntity<ApiResponse<ChatRoomMemberResponse>> joinByInviteToken(
            @PathVariable String token, Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        ChatRoomMemberResponse response = groupInviteService.redeemInviteByToken(token, actorId);
        boolean pending = ChatMemberStatus.PENDING_APPROVAL.name().equals(response.status());
        HttpStatus status = pending ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
        String message = pending ? "Join request submitted" : "Joined group chat";
        return ResponseEntity.status(status).body(ApiResponse.ok(response, message));
    }
}
