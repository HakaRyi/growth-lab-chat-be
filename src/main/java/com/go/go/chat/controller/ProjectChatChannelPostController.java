package com.go.go.chat.controller;

import com.go.go.chat.dto.ChatChannelPostCommentCreateRequest;
import com.go.go.chat.dto.ChatChannelPostCommentReactionResponse;
import com.go.go.chat.dto.ChatChannelPostCommentResponse;
import com.go.go.chat.dto.ChatChannelPostCommentUpdateRequest;
import com.go.go.chat.dto.ChatChannelPostCreateRequest;
import com.go.go.chat.dto.ChatChannelPostPageResponse;
import com.go.go.chat.dto.ChatChannelPostReactionRequest;
import com.go.go.chat.dto.ChatChannelPostReactionResponse;
import com.go.go.chat.dto.ChatChannelPostResponse;
import com.go.go.chat.dto.ChatChannelPostScheduleRequest;
import com.go.go.chat.dto.ChatChannelPostShareRequest;
import com.go.go.chat.dto.ChatChannelPostShareResponse;
import com.go.go.chat.dto.ChatChannelPostUpdateRequest;
import com.go.go.chat.enums.ChatChannelPostStatus;
import com.go.go.chat.service.ChatChannelPostService;
import com.go.go.chat.service.ChatChannelPostService.CommentCreateResult;
import com.go.go.chat.service.ChatChannelPostService.PostCreateResult;
import com.go.go.chat.service.ChatChannelPostService.PostShareResult;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for posts, reactions, and sharing inside Project Channels ({@code F05}). */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/projects/{projectId}/chat-channels/{channelId}/posts")
public class ProjectChatChannelPostController {

    private final ChatChannelPostService postService;
    private final AuthenticatedAccountResolver authenticatedAccountResolver;

    @PostMapping
    public ResponseEntity<ApiResponse<ChatChannelPostResponse>> createPost(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @Valid @RequestBody ChatChannelPostCreateRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        PostCreateResult result = postService.createProjectPost(projectId, channelId, callerAccountId, request);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        String message = result.created() ? "Post created" : "Post already exists";
        return ResponseEntity.status(status).body(ApiResponse.ok(result.post(), message));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<ChatChannelPostPageResponse>> listPosts(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @RequestParam(required = false) String before,
            @RequestParam(required = false) Integer size,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(
                ApiResponse.ok(postService.listProjectPosts(projectId, channelId, callerAccountId, before, size)));
    }

    @GetMapping("/search")
    public ResponseEntity<ApiResponse<List<ChatChannelPostResponse>>> searchPosts(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @RequestParam String q,
            @RequestParam(required = false) Integer limit,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.searchProjectChannelPosts(projectId, channelId, callerAccountId, q, limit)));
    }

    @GetMapping("/pinned")
    public ResponseEntity<ApiResponse<List<ChatChannelPostResponse>>> listPinnedPosts(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(
                ApiResponse.ok(postService.listPinnedProjectChannelPosts(projectId, channelId, callerAccountId)));
    }

    @GetMapping("/drafts")
    public ResponseEntity<ApiResponse<List<ChatChannelPostResponse>>> listDrafts(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @RequestParam(required = false) ChatChannelPostStatus status,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(
                ApiResponse.ok(postService.listProjectDraftPosts(projectId, channelId, callerAccountId, status)));
    }

    @PostMapping("/{postId}/schedule")
    public ResponseEntity<ApiResponse<ChatChannelPostResponse>> schedulePost(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            @Valid @RequestBody ChatChannelPostScheduleRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.scheduleProjectPost(projectId, channelId, postId, callerAccountId, request),
                "Post scheduled"));
    }

    @DeleteMapping("/{postId}/schedule")
    public ResponseEntity<ApiResponse<ChatChannelPostResponse>> cancelSchedule(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.cancelProjectPostSchedule(projectId, channelId, postId, callerAccountId),
                "Schedule canceled"));
    }

    @PostMapping("/{postId}/publish")
    public ResponseEntity<ApiResponse<ChatChannelPostResponse>> publishDraft(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.publishProjectDraftPost(projectId, channelId, postId, callerAccountId),
                "Post published"));
    }

    @GetMapping("/{postId}")
    public ResponseEntity<ApiResponse<ChatChannelPostResponse>> getPost(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(
                ApiResponse.ok(postService.getProjectPost(projectId, channelId, postId, callerAccountId)));
    }

    @PatchMapping("/{postId}")
    public ResponseEntity<ApiResponse<ChatChannelPostResponse>> updatePost(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            @Valid @RequestBody ChatChannelPostUpdateRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.updateProjectPost(projectId, channelId, postId, callerAccountId, request),
                "Post updated"));
    }

    @DeleteMapping("/{postId}")
    public ResponseEntity<ApiResponse<ChatChannelPostResponse>> deletePost(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.deleteProjectPost(projectId, channelId, postId, callerAccountId),
                "Post deleted"));
    }

    @PostMapping("/{postId}/pin")
    public ResponseEntity<ApiResponse<ChatChannelPostResponse>> pinPost(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.pinProjectChannelPost(projectId, channelId, postId, callerAccountId),
                "Post pinned"));
    }

    @DeleteMapping("/{postId}/pin")
    public ResponseEntity<ApiResponse<ChatChannelPostResponse>> unpinPost(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.unpinProjectChannelPost(projectId, channelId, postId, callerAccountId),
                "Post unpinned"));
    }

    @PutMapping("/{postId}/reactions/me")
    public ResponseEntity<ApiResponse<ChatChannelPostReactionResponse>> upsertReaction(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            @Valid @RequestBody ChatChannelPostReactionRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.upsertProjectPostReaction(projectId, channelId, postId, callerAccountId, request),
                "Reaction updated"));
    }

    @DeleteMapping("/{postId}/reactions/me")
    public ResponseEntity<Void> removeReaction(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        postService.removeProjectPostReaction(projectId, channelId, postId, callerAccountId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{postId}/shares")
    public ResponseEntity<ApiResponse<ChatChannelPostShareResponse>> sharePost(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            @Valid @RequestBody ChatChannelPostShareRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        PostShareResult result =
                postService.shareProjectPost(projectId, channelId, postId, callerAccountId, request);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        String message = result.created() ? "Post shared" : "Post already shared";
        return ResponseEntity.status(status).body(ApiResponse.ok(result.share(), message));
    }

    @GetMapping("/{postId}/comments")
    public ResponseEntity<ApiResponse<List<ChatChannelPostCommentResponse>>> listComments(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.listProjectPostComments(projectId, channelId, postId, callerAccountId)));
    }

    @PostMapping("/{postId}/comments")
    public ResponseEntity<ApiResponse<ChatChannelPostCommentResponse>> createComment(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            @Valid @RequestBody ChatChannelPostCommentCreateRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        CommentCreateResult result =
                postService.createProjectPostComment(projectId, channelId, postId, callerAccountId, request);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        String message = result.created() ? "Comment created" : "Comment already exists";
        return ResponseEntity.status(status).body(ApiResponse.ok(result.comment(), message));
    }

    @PatchMapping("/{postId}/comments/{commentId}")
    public ResponseEntity<ApiResponse<ChatChannelPostCommentResponse>> updateComment(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            @PathVariable UUID commentId,
            @Valid @RequestBody ChatChannelPostCommentUpdateRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.updateProjectPostComment(
                        projectId, channelId, postId, commentId, callerAccountId, request),
                "Comment updated"));
    }

    @DeleteMapping("/{postId}/comments/{commentId}")
    public ResponseEntity<Void> deleteComment(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            @PathVariable UUID commentId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        postService.deleteProjectPostComment(projectId, channelId, postId, commentId, callerAccountId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{postId}/comments/{commentId}/reactions/me")
    public ResponseEntity<ApiResponse<ChatChannelPostCommentReactionResponse>> upsertCommentReaction(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            @PathVariable UUID commentId,
            @Valid @RequestBody ChatChannelPostReactionRequest request,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        return ResponseEntity.ok(ApiResponse.ok(
                postService.upsertProjectPostCommentReaction(
                        projectId, channelId, postId, commentId, callerAccountId, request),
                "Comment reaction saved"));
    }

    @DeleteMapping("/{postId}/comments/{commentId}/reactions/me")
    public ResponseEntity<Void> removeCommentReaction(
            @PathVariable UUID projectId,
            @PathVariable UUID channelId,
            @PathVariable UUID postId,
            @PathVariable UUID commentId,
            Authentication authentication) {
        UUID callerAccountId = authenticatedAccountResolver.requireAccountId(authentication);
        postService.removeProjectPostCommentReaction(projectId, channelId, postId, commentId, callerAccountId);
        return ResponseEntity.noContent().build();
    }
}
