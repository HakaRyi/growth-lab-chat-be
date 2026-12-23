package com.go.go.chat.controller;

import com.go.go.chat.dto.ChatRoomAppearanceResponse;
import com.go.go.chat.dto.UpdateChatRoomAppearanceRequest;
import com.go.go.chat.service.ChatRoomAppearanceService;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for shared wallpaper and bubble appearance settings in DM and Group chat rooms. */
@RestController
@RequestMapping("/api/v1/chat/rooms/{roomId}/appearance")
@RequiredArgsConstructor
@Tag(name = "Chat Room Appearance", description = "Get, update, or reset shared room wallpaper and bubble style")
@SecurityRequirement(name = "bearerAuth")
public class ChatRoomAppearanceController {

    private final ChatRoomAppearanceService chatRoomAppearanceService;
    private final AuthenticatedAccountResolver authenticatedAccountResolver;

    @GetMapping
    @Operation(
            summary = "Get room appearance",
            description = "Returns the shared wallpaper and bubble settings for a direct message or group chat room.")
    public ResponseEntity<ApiResponse<ChatRoomAppearanceResponse>> getRoomAppearance(
            @PathVariable UUID roomId, Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(
                ApiResponse.ok(chatRoomAppearanceService.getRoomAppearance(roomId, callerAccountId)));
    }

    @PutMapping
    @Operation(
            summary = "Update room appearance",
            description = "Updates the shared wallpaper and bubble settings for everyone in the chat room.")
    public ResponseEntity<ApiResponse<ChatRoomAppearanceResponse>> updateRoomAppearance(
            @PathVariable UUID roomId,
            @Valid @RequestBody UpdateChatRoomAppearanceRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatRoomAppearanceService.updateRoomAppearance(roomId, callerAccountId, request)));
    }

    @DeleteMapping
    @Operation(
            summary = "Reset room appearance",
            description = "Resets the shared room wallpaper and bubble settings back to the default style.")
    public ResponseEntity<ApiResponse<ChatRoomAppearanceResponse>> resetRoomAppearance(
            @PathVariable UUID roomId, Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(
                ApiResponse.ok(chatRoomAppearanceService.resetRoomAppearance(roomId, callerAccountId)));
    }
}
