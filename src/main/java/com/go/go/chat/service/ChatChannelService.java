package com.go.go.chat.service;

import com.go.go.chat.contract.ChatRoomSummaryResponse;
import com.go.go.chat.dto.ChatChannelCreateRequest;
import com.go.go.chat.dto.ChatChannelDetailResponse;
import com.go.go.chat.dto.ChatChannelUpdateRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest;
import com.go.go.chat.dto.ChatJoinRequestResponse;
import com.go.go.chat.dto.ChatRoomAddMemberRequest;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.ChatRoomPageResponse;
import java.util.List;
import java.util.UUID;

/** Service contract for Project Channels, Default Project Channels, and Global Channels ({@code F03}, {@code F04}). */
public interface ChatChannelService {

    record ChannelCreateResult(ChatChannelDetailResponse channel, boolean created) {
    }

    ChannelCreateResult createProjectChannel(
            UUID projectId, UUID callerAccountId, String idempotencyKey, ChatChannelCreateRequest request);

    ChatRoomPageResponse<ChatRoomSummaryResponse> listProjectChannels(
            UUID projectId, UUID callerAccountId, boolean archived, int page, int size);

    ChatChannelDetailResponse getProjectChannelDetail(UUID projectId, UUID channelId, UUID callerAccountId);

    ChatChannelDetailResponse updateProjectChannelSettings(
            UUID projectId, UUID channelId, UUID callerAccountId, ChatChannelUpdateRequest request);

    ChatRoomMemberResponse addProjectChannelMember(
            UUID projectId, UUID channelId, UUID callerAccountId, ChatRoomAddMemberRequest request);

    List<ChatJoinRequestResponse> listProjectChannelJoinRequests(
            UUID projectId, UUID channelId, UUID callerAccountId);

    ChatRoomMemberResponse handleProjectChannelJoinRequest(
            UUID projectId,
            UUID channelId,
            UUID requestId,
            ChatJoinRequestDecisionRequest decision,
            UUID callerAccountId);

    void removeProjectChannelMember(UUID projectId, UUID channelId, UUID callerAccountId, UUID targetAccountId);

    ChatChannelDetailResponse archiveProjectChannel(UUID projectId, UUID channelId, UUID callerAccountId);

    ChatChannelDetailResponse unarchiveProjectChannel(UUID projectId, UUID channelId, UUID callerAccountId);

    ChannelCreateResult createGlobalChannel(
            UUID callerAccountId, String idempotencyKey, ChatChannelCreateRequest request);

    ChatRoomPageResponse<ChatRoomSummaryResponse> listGlobalChannels(
            UUID callerAccountId, boolean archived, int page, int size);

    ChatChannelDetailResponse getGlobalChannelDetail(UUID channelId, UUID callerAccountId);

    ChatChannelDetailResponse updateGlobalChannelSettings(
            UUID channelId, UUID callerAccountId, ChatChannelUpdateRequest request);

    ChatRoomMemberResponse addGlobalChannelMember(
            UUID channelId, UUID callerAccountId, ChatRoomAddMemberRequest request);

    List<ChatJoinRequestResponse> listGlobalChannelJoinRequests(UUID channelId, UUID callerAccountId);

    ChatRoomMemberResponse handleGlobalChannelJoinRequest(
            UUID channelId, UUID requestId, ChatJoinRequestDecisionRequest decision, UUID callerAccountId);

    void removeGlobalChannelMember(UUID channelId, UUID callerAccountId, UUID targetAccountId);

    ChatChannelDetailResponse archiveGlobalChannel(UUID channelId, UUID callerAccountId);

    ChatChannelDetailResponse unarchiveGlobalChannel(UUID channelId, UUID callerAccountId);

    void ensureDefaultProjectChannel(UUID projectId, UUID ownerAccountId);

    void syncMemberToDefaultProjectChannel(UUID projectId, UUID accountId, UUID addedBy);

    void revokeMemberFromProjectChannels(UUID projectId, UUID accountId, UUID revokedBy);

    int backfillMissingDefaultProjectChannels();
}
