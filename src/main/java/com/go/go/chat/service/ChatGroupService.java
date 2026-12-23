package com.go.go.chat.service;

import com.go.go.chat.contract.ChatRoomSummaryResponse;
import com.go.go.chat.dto.ChatGroupAdminTransferRequest;
import com.go.go.chat.dto.ChatGroupCreateRequest;
import com.go.go.chat.dto.ChatGroupDetailResponse;
import com.go.go.chat.dto.ChatGroupJoinPreviewResponse;
import com.go.go.chat.dto.ChatGroupUpdateRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest;
import com.go.go.chat.dto.ChatJoinRequestResponse;
import com.go.go.chat.dto.ChatRoomAddMemberRequest;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.ChatRoomPageResponse;
import java.util.List;
import java.util.UUID;

/**
 * Service contract for Project-scoped, Default Project, and Global Group Chat management (F02 / GOP-18..22).
 * Pass {@code projectId = null} for Global/Standalone Groups.
 */
public interface ChatGroupService {

    record GroupCreateResult(ChatGroupDetailResponse group, boolean created) {}

    GroupCreateResult createGroup(
            UUID projectId, ChatGroupCreateRequest request, String idempotencyKey, UUID actorId);

    ChatRoomPageResponse<ChatRoomSummaryResponse> listMyGroups(
            UUID projectId, boolean archived, int page, int size, UUID actorId);

    ChatGroupDetailResponse getGroupDetail(UUID projectId, UUID groupId, UUID actorId);

    ChatGroupDetailResponse updateGroup(UUID projectId, UUID groupId, ChatGroupUpdateRequest request, UUID actorId);

    ChatRoomMemberResponse addMember(UUID projectId, UUID groupId, ChatRoomAddMemberRequest request, UUID actorId);

    List<ChatJoinRequestResponse> listJoinRequests(UUID projectId, UUID groupId, UUID actorId);

    ChatRoomMemberResponse handleJoinRequest(
            UUID projectId, UUID groupId, UUID requestId, ChatJoinRequestDecisionRequest decision, UUID actorId);

    void removeMember(UUID projectId, UUID groupId, UUID targetAccountId, UUID actorId);

    ChatGroupDetailResponse transferAdmin(
            UUID projectId, UUID groupId, ChatGroupAdminTransferRequest request, UUID actorId);

    void leaveGroup(UUID projectId, UUID groupId, UUID actorId);

    ChatGroupDetailResponse archiveGroup(UUID projectId, UUID groupId, UUID actorId);

    ChatGroupJoinPreviewResponse getJoinPreview(UUID projectId, UUID groupId, UUID actorId);

    ChatRoomMemberResponse joinGroupByLink(UUID projectId, UUID groupId, UUID actorId);
}
