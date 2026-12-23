package com.go.go.chat.controller;

import com.go.go.chat.contract.ChatRoomSummaryResponse;
import com.go.go.chat.dto.ChatGroupAdminTransferRequest;
import com.go.go.chat.dto.ChatGroupCreateRequest;
import com.go.go.chat.dto.ChatGroupDetailResponse;
import com.go.go.chat.dto.ChatGroupInviteLinkResponse;
import com.go.go.chat.dto.ChatGroupJoinPreviewResponse;
import com.go.go.chat.dto.ChatGroupUpdateRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest;
import com.go.go.chat.dto.ChatJoinRequestResponse;
import com.go.go.chat.dto.ChatRoomAddMemberRequest;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.dto.CreateGroupInviteLinkRequest;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.service.ChatGroupInviteService;
import com.go.go.chat.service.ChatGroupService;
import com.go.go.chat.service.ChatGroupService.GroupCreateResult;
import com.go.go.common.ApiResponse;
import com.go.go.common.security.AuthenticatedAccountResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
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

/**
 * REST endpoints for Global / Standalone Group Chat ({@code projectId == null}) (F02 / GOP-18..22).
 */
@Validated
@RestController
@RequestMapping("/api/v1/chat/groups")
@RequiredArgsConstructor
@Tag(name = "Global Chat Group", description = "Standalone Group Chat outside any Project (requires >= 3 enabled accounts)")
@SecurityRequirement(name = "bearerAuth")
public class GlobalChatGroupController {

    private final ChatGroupService groupService;
    private final ChatGroupInviteService groupInviteService;
    private final AuthenticatedAccountResolver accountResolver;

    @PostMapping
    @Operation(summary = "Create a Standalone Global Group Chat (requires >= 3 enabled accounts including creator)")
    public ResponseEntity<ApiResponse<ChatGroupDetailResponse>> createGroup(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ChatGroupCreateRequest request,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        GroupCreateResult result = groupService.createGroup(null, request, idempotencyKey, actorId);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        String message = result.created() ? "Group created" : "Group already created";
        return ResponseEntity.status(status).body(ApiResponse.ok(result.group(), message));
    }

    @GetMapping
    @Operation(summary = "List Global Group Chats joined by the current user")
    public ResponseEntity<ApiResponse<ChatRoomPageResponse<ChatRoomSummaryResponse>>> listMyGroups(
            @RequestParam(defaultValue = "false") boolean archived,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(
                ApiResponse.ok(groupService.listMyGroups(null, archived, page, size, actorId)));
    }

    @GetMapping("/{groupId}")
    @Operation(summary = "Get Global Group Chat details and active members")
    public ResponseEntity<ApiResponse<ChatGroupDetailResponse>> getGroupDetail(
            @PathVariable UUID groupId,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(groupService.getGroupDetail(null, groupId, actorId)));
    }

    @PatchMapping("/{groupId}")
    @Operation(summary = "Update Global Group name, description, avatar, or requireApproval toggle (Group Admin only)")
    public ResponseEntity<ApiResponse<ChatGroupDetailResponse>> updateGroup(
            @PathVariable UUID groupId,
            @Valid @RequestBody ChatGroupUpdateRequest request,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                groupService.updateGroup(null, groupId, request, actorId), "Group updated"));
    }

    @GetMapping("/{groupId}/join-preview")
    @Operation(summary = "Preview a Global Group Chat from a shared link before joining")
    public ResponseEntity<ApiResponse<ChatGroupJoinPreviewResponse>> getJoinPreview(
            @PathVariable UUID groupId,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(groupService.getJoinPreview(null, groupId, actorId)));
    }

    @PostMapping("/{groupId}/join")
    @Operation(summary = "Self-join a Global Group Chat via invite link (enters PENDING_APPROVAL if requireApproval is true)")
    public ResponseEntity<ApiResponse<ChatRoomMemberResponse>> joinGroupByLink(
            @PathVariable UUID groupId,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        ChatRoomMemberResponse response = groupService.joinGroupByLink(null, groupId, actorId);
        boolean pending = ChatMemberStatus.PENDING_APPROVAL.name().equals(response.status());
        HttpStatus status = pending ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
        String message = pending ? "Join request submitted" : "Joined group chat";
        return ResponseEntity.status(status).body(ApiResponse.ok(response, message));
    }

    @PostMapping("/{groupId}/invite-links")
    @Operation(summary = "Generate a tokenized invitation link for a Global Group Chat (Group Admin only)")
    public ResponseEntity<ApiResponse<ChatGroupInviteLinkResponse>> createInviteLink(
            @PathVariable UUID groupId,
            @Valid @RequestBody(required = false) CreateGroupInviteLinkRequest request,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        ChatGroupInviteLinkResponse response = groupInviteService.createInviteLink(null, groupId, request, actorId);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(response, "Invite link created"));
    }

    @GetMapping("/{groupId}/invite-links")
    @Operation(summary = "List invitation links for a Global Group Chat (Group Admin only)")
    public ResponseEntity<ApiResponse<List<ChatGroupInviteLinkResponse>>> listInviteLinks(
            @PathVariable UUID groupId, Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(groupInviteService.listInviteLinks(null, groupId, actorId)));
    }

    @DeleteMapping("/{groupId}/invite-links/{linkId}")
    @Operation(summary = "Revoke an active invitation link for a Global Group Chat (Group Admin only)")
    public ResponseEntity<ApiResponse<ChatGroupInviteLinkResponse>> revokeInviteLink(
            @PathVariable UUID groupId, @PathVariable UUID linkId, Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                groupInviteService.revokeInviteLink(null, groupId, linkId, actorId), "Invite link revoked"));
    }

    @PostMapping("/{groupId}/members")
    @Operation(summary = "Add an enabled Go account to Global Group Chat")
    public ResponseEntity<ApiResponse<ChatRoomMemberResponse>> addMember(
            @PathVariable UUID groupId,
            @Valid @RequestBody ChatRoomAddMemberRequest request,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        ChatRoomMemberResponse response = groupService.addMember(null, groupId, request, actorId);
        boolean pending = ChatMemberStatus.PENDING_APPROVAL.name().equals(response.status());
        HttpStatus status = pending ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
        String message = pending ? "Join request submitted" : "Member added to group";
        return ResponseEntity.status(status).body(ApiResponse.ok(response, message));
    }

    @GetMapping("/{groupId}/join-requests")
    @Operation(summary = "List pending join requests for a Global Group (Group Admin only)")
    public ResponseEntity<ApiResponse<List<ChatJoinRequestResponse>>> listJoinRequests(
            @PathVariable UUID groupId,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(groupService.listJoinRequests(null, groupId, actorId)));
    }

    @PatchMapping("/{groupId}/join-requests/{requestId}")
    @Operation(summary = "Approve or reject a pending join request for a Global Group (Group Admin only)")
    public ResponseEntity<ApiResponse<ChatRoomMemberResponse>> handleJoinRequest(
            @PathVariable UUID groupId,
            @PathVariable UUID requestId,
            @Valid @RequestBody ChatJoinRequestDecisionRequest decision,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                groupService.handleJoinRequest(null, groupId, requestId, decision, actorId),
                "Join request processed"));
    }

    @DeleteMapping("/{groupId}/members/{accountId}")
    @Operation(summary = "Remove a member from a Global Group and revoke WebSocket access (Group Admin only)")
    public ResponseEntity<Void> removeMember(
            @PathVariable UUID groupId,
            @PathVariable UUID accountId,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        groupService.removeMember(null, groupId, accountId, actorId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{groupId}/admin-transfers")
    @Operation(summary = "Transfer Global Group Admin role to another active member before leaving")
    public ResponseEntity<ApiResponse<ChatGroupDetailResponse>> transferAdmin(
            @PathVariable UUID groupId,
            @Valid @RequestBody ChatGroupAdminTransferRequest request,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                groupService.transferAdmin(null, groupId, request, actorId),
                "Group admin transferred"));
    }

    @DeleteMapping("/{groupId}/members/me")
    @Operation(summary = "Leave Global Group Chat (sole admin transfers first; blocks if remaining active members < 3)")
    public ResponseEntity<Void> leaveGroup(
            @PathVariable UUID groupId,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        groupService.leaveGroup(null, groupId, actorId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{groupId}/archive")
    @Operation(summary = "Archive a Global Group Chat to read-only state (Group Admin only)")
    public ResponseEntity<ApiResponse<ChatGroupDetailResponse>> archiveGroup(
            @PathVariable UUID groupId,
            Authentication authentication) {
        UUID actorId = accountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                groupService.archiveGroup(null, groupId, actorId),
                "Group archived"));
    }
}
