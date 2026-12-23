package com.go.go.chat.service;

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
import com.go.go.chat.entities.ChatChannelPostDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.enums.ChatChannelPostStatus;
import java.util.List;
import java.util.UUID;

/** Service contract for Channel posts, cursor pagination, reactions, and post sharing ({@code F05}). */
public interface ChatChannelPostService {

    record PostCreateResult(ChatChannelPostResponse post, boolean created) {
    }

    record PostShareResult(ChatChannelPostShareResponse share, boolean created) {
    }

    record CommentCreateResult(ChatChannelPostCommentResponse comment, boolean created) {
    }

    PostCreateResult createProjectPost(
            UUID projectId, UUID channelId, UUID callerAccountId, ChatChannelPostCreateRequest request);

    ChatChannelPostPageResponse listProjectPosts(
            UUID projectId, UUID channelId, UUID callerAccountId, String beforeCursor, Integer size);

    ChatChannelPostResponse getProjectPost(UUID projectId, UUID channelId, UUID postId, UUID callerAccountId);

    ChatChannelPostResponse updateProjectPost(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId, ChatChannelPostUpdateRequest request);

    ChatChannelPostResponse deleteProjectPost(UUID projectId, UUID channelId, UUID postId, UUID callerAccountId);

    ChatChannelPostReactionResponse upsertProjectPostReaction(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostReactionRequest request);

    void removeProjectPostReaction(UUID projectId, UUID channelId, UUID postId, UUID callerAccountId);

    PostShareResult shareProjectPost(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostShareRequest request);

    PostCreateResult createGlobalPost(
            UUID channelId, UUID callerAccountId, ChatChannelPostCreateRequest request);

    ChatChannelPostPageResponse listGlobalPosts(
            UUID channelId, UUID callerAccountId, String beforeCursor, Integer size);

    ChatChannelPostResponse getGlobalPost(UUID channelId, UUID postId, UUID callerAccountId);

    ChatChannelPostResponse updateGlobalPost(
            UUID channelId, UUID postId, UUID callerAccountId, ChatChannelPostUpdateRequest request);

    ChatChannelPostResponse deleteGlobalPost(UUID channelId, UUID postId, UUID callerAccountId);

    ChatChannelPostReactionResponse upsertGlobalPostReaction(
            UUID channelId, UUID postId, UUID callerAccountId, ChatChannelPostReactionRequest request);

    void removeGlobalPostReaction(UUID channelId, UUID postId, UUID callerAccountId);

    PostShareResult shareGlobalPost(
            UUID channelId, UUID postId, UUID callerAccountId, ChatChannelPostShareRequest request);

    List<ChatChannelPostCommentResponse> listProjectPostComments(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId);

    CommentCreateResult createProjectPostComment(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostCommentCreateRequest request);

    ChatChannelPostCommentResponse updateProjectPostComment(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID commentId,
            UUID callerAccountId,
            ChatChannelPostCommentUpdateRequest request);

    void deleteProjectPostComment(
            UUID projectId, UUID channelId, UUID postId, UUID commentId, UUID callerAccountId);

    List<ChatChannelPostCommentResponse> listGlobalPostComments(
            UUID channelId, UUID postId, UUID callerAccountId);

    CommentCreateResult createGlobalPostComment(
            UUID channelId, UUID postId, UUID callerAccountId, ChatChannelPostCommentCreateRequest request);

    ChatChannelPostCommentResponse updateGlobalPostComment(
            UUID channelId,
            UUID postId,
            UUID commentId,
            UUID callerAccountId,
            ChatChannelPostCommentUpdateRequest request);

    void deleteGlobalPostComment(UUID channelId, UUID postId, UUID commentId, UUID callerAccountId);

    ChatChannelPostCommentReactionResponse upsertProjectPostCommentReaction(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID commentId,
            UUID callerAccountId,
            ChatChannelPostReactionRequest request);

    void removeProjectPostCommentReaction(
            UUID projectId, UUID channelId, UUID postId, UUID commentId, UUID callerAccountId);

    ChatChannelPostCommentReactionResponse upsertGlobalPostCommentReaction(
            UUID channelId,
            UUID postId,
            UUID commentId,
            UUID callerAccountId,
            ChatChannelPostReactionRequest request);

    void removeGlobalPostCommentReaction(UUID channelId, UUID postId, UUID commentId, UUID callerAccountId);

    List<ChatChannelPostResponse> searchProjectChannelPosts(
            UUID projectId, UUID channelId, UUID callerAccountId, String query, Integer limit);

    List<ChatChannelPostResponse> searchGlobalChannelPosts(
            UUID channelId, UUID callerAccountId, String query, Integer limit);

    List<ChatChannelPostResponse> listPinnedProjectChannelPosts(
            UUID projectId, UUID channelId, UUID callerAccountId);

    List<ChatChannelPostResponse> listPinnedGlobalChannelPosts(UUID channelId, UUID callerAccountId);

    ChatChannelPostResponse pinProjectChannelPost(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId);

    ChatChannelPostResponse pinGlobalChannelPost(UUID channelId, UUID postId, UUID callerAccountId);

    ChatChannelPostResponse unpinProjectChannelPost(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId);

    ChatChannelPostResponse unpinGlobalChannelPost(UUID channelId, UUID postId, UUID callerAccountId);

    List<ChatChannelPostResponse> listProjectDraftPosts(
            UUID projectId, UUID channelId, UUID callerAccountId, ChatChannelPostStatus statusFilter);

    List<ChatChannelPostResponse> listGlobalDraftPosts(
            UUID channelId, UUID callerAccountId, ChatChannelPostStatus statusFilter);

    ChatChannelPostResponse scheduleProjectPost(
            UUID projectId,
            UUID channelId,
            UUID postId,
            UUID callerAccountId,
            ChatChannelPostScheduleRequest request);

    ChatChannelPostResponse scheduleGlobalPost(
            UUID channelId, UUID postId, UUID callerAccountId, ChatChannelPostScheduleRequest request);

    ChatChannelPostResponse cancelProjectPostSchedule(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId);

    ChatChannelPostResponse cancelGlobalPostSchedule(UUID channelId, UUID postId, UUID callerAccountId);

    ChatChannelPostResponse publishProjectDraftPost(
            UUID projectId, UUID channelId, UUID postId, UUID callerAccountId);

    ChatChannelPostResponse publishGlobalDraftPost(UUID channelId, UUID postId, UUID callerAccountId);

    ChatChannelPostDocument completeScheduledPublication(ChatRoomDocument room, ChatChannelPostDocument claimedPost);
}
