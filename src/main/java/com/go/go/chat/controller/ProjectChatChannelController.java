package com.go.go.chat.controller;

import com.go.go.chat.contract.ChatRoomSummaryResponse;
import com.go.go.chat.dto.ChatChannelCreateRequest;
import com.go.go.chat.dto.ChatChannelDetailResponse;
import com.go.go.chat.dto.ChatChannelUpdateRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest;
import com.go.go.chat.dto.ChatJoinRequestResponse;
import com.go.go.chat.dto.ChatRoomAddMemberRequest;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.service.ChatChannelService;
import com.go.go.chat.service.ChatChannelService.ChannelCreateResult;
import com.go.go.common.ApiResponse;
import com.go.go.common.security.AuthenticatedAccountResolver;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for Project-scoped Channels ({@code /api/v1/projects/{projectId}/chat-channels}). */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/projects/{projectId}/chat-channels")
public class ProjectChatChannelController {

    private final ChatChannelService chatChannelService;
    private final AuthenticatedAccountResolver authenticatedAccountResolver;

    @PostMapping
    public ResponseEntity<ApiResponse<ChatChannelDetailResponse>> createChannel(
            @PathVariable UUID projectId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ChatChannelCreateRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        ChannelCreateResult result =
                chatChannelService.createProjectChannel(projectId, callerAccountId, idempotencyKey, request);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        String message = result.created() ? "Channel created" : "Channel already exists";
        return ResponseEntity.status(status).body(ApiResponse.ok(result.channel(), message));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<ChatRoomPageResponse<ChatRoomSummaryResponse>>> listChannels(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "false") boolean archived,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatChannelService.listProjectChannels(projectId, callerAccountId, archived, page, size)));
    }

    @GetMapping("/{channelId}")
    public ResponseEntity<ApiResponse<ChatChannelDetailResponse>> getChannelDetail(
            @PathVariable UUID projectId, @PathVariable UUID channelId, Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(
                ApiResponse.ok(chatChannelService.getProjectChannelDetail(projectId, channelId, callerAccountId)));
    }

    @PatchMapping("/{channelId}")
    public ResponseEntity<ApiResponse<ChatChannelDetailResponse>> updateChannel(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @Valid @RequestBody ChatChannelUpdateRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatChannelService.updateProjectChannelSettings(projectId, channelId, callerAccountId, request),
                "Channel updated"));
    }

    @PostMapping("/{channelId}/members")
    public ResponseEntity<ApiResponse<ChatRoomMemberResponse>> addMember(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @Valid @RequestBody ChatRoomAddMemberRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        ChatRoomMemberResponse response =
                chatChannelService.addProjectChannelMember(projectId, channelId, callerAccountId, request);
        boolean pending = ChatMemberStatus.PENDING_APPROVAL.name().equals(response.status());
        HttpStatus status = pending ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
        String message = pending ? "Join request submitted" : "Member added to channel";
        return ResponseEntity.status(status).body(ApiResponse.ok(response, message));
    }

    @GetMapping("/{channelId}/join-requests")
    public ResponseEntity<ApiResponse<List<ChatJoinRequestResponse>>> listJoinRequests(
            @PathVariable UUID projectId, @PathVariable UUID channelId, Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatChannelService.listProjectChannelJoinRequests(projectId, channelId, callerAccountId)));
    }

    @PatchMapping("/{channelId}/join-requests/{requestId}")
    public ResponseEntity<ApiResponse<ChatRoomMemberResponse>> handleJoinRequest(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID requestId,
            @Valid @RequestBody ChatJoinRequestDecisionRequest decision,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatChannelService.handleProjectChannelJoinRequest(
                        projectId, channelId, requestId, decision, callerAccountId),
                "Join request processed"));
    }

    @DeleteMapping("/{channelId}/members/{accountId}")
    public ResponseEntity<Void> removeMember(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID accountId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        chatChannelService.removeProjectChannelMember(projectId, channelId, callerAccountId, accountId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{channelId}/archive")
    public ResponseEntity<ApiResponse<ChatChannelDetailResponse>> archiveChannel(
            @PathVariable UUID projectId, @PathVariable UUID channelId, Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatChannelService.archiveProjectChannel(projectId, channelId, callerAccountId),
                "Channel archived"));
    }

    @DeleteMapping("/{channelId}/archive")
    public ResponseEntity<ApiResponse<ChatChannelDetailResponse>> unarchiveChannel(
            @PathVariable UUID projectId, @PathVariable UUID channelId, Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatChannelService.unarchiveProjectChannel(projectId, channelId, callerAccountId),
                "Channel restored"));
    }
}
