package com.go.go.chat.controller;

import com.go.go.chat.dto.AttachmentPresignRequest;
import com.go.go.chat.dto.AttachmentPresignResponse;
import com.go.go.chat.dto.AttachmentUrlResponse;
import com.go.go.chat.dto.ChatRoomAttachmentItemResponse;
import com.go.go.chat.enums.ChatAttachmentMediaKind;
import com.go.go.chat.service.ChatAttachmentService;
import com.go.go.common.ApiResponse;
import com.go.go.common.security.AuthenticatedAccountResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** REST controller for presigned AWS S3 media attachment uploads and downloads in Chat rooms. */
@RestController
@RequestMapping("/api/v1/chat/rooms/{roomId}/attachments")
@RequiredArgsConstructor
@Tag(name = "Chat Attachments", description = "Presigned AWS S3 upload and download URLs for chat attachments")
@SecurityRequirement(name = "bearerAuth")
public class ChatAttachmentController {

    private final ChatAttachmentService chatAttachmentService;
    private final AuthenticatedAccountResolver authenticatedAccountResolver;

    @GetMapping
    @Operation(
            summary = "List sent image or document attachments in a room",
            description =
                    "Returns attached message media in reverse chronological order, excluding revoked, hidden, or pre-join messages.")
    public ResponseEntity<ApiResponse<List<ChatRoomAttachmentItemResponse>>> listRoomAttachments(
            @PathVariable UUID roomId,
            @RequestParam(required = false) ChatAttachmentMediaKind mediaKind,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Instant beforeAttachedAt,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatAttachmentService.listRoomAttachments(
                        roomId, callerAccountId, mediaKind, limit, beforeAttachedAt)));
    }

    @PostMapping("/presign")
    @Operation(
            summary = "Request a presigned upload URL",
            description = "Validates room write access, MIME allowlist, and file size, then returns a short-lived S3 PUT URL.")
    public ResponseEntity<ApiResponse<AttachmentPresignResponse>> presignUpload(
            @PathVariable UUID roomId,
            @Valid @RequestBody AttachmentPresignRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatAttachmentService.presignUpload(roomId, callerAccountId, request)));
    }

    @GetMapping("/{attachmentId}/url")
    @Operation(
            summary = "Request a presigned download URL",
            description = "Verifies active room membership and attachment state, then returns a short-lived S3 GET URL.")
    public ResponseEntity<ApiResponse<AttachmentUrlResponse>> getDownloadUrl(
            @PathVariable UUID roomId,
            @PathVariable UUID attachmentId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                chatAttachmentService.createDownloadUrl(roomId, attachmentId, callerAccountId)));
    }

    @DeleteMapping("/{attachmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
            summary = "Cancel a pending attachment",
            description = "Deletes an unattached PENDING attachment owned by the caller from both S3 and MongoDB.")
    public void deletePendingAttachment(
            @PathVariable UUID roomId,
            @PathVariable UUID attachmentId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        chatAttachmentService.deletePendingAttachment(roomId, attachmentId, callerAccountId);
    }
}
