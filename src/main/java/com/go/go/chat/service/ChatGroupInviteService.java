package com.go.go.chat.service;

import com.go.go.chat.dto.ChatGroupInviteLinkResponse;
import com.go.go.chat.dto.ChatGroupInvitePreviewResponse;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.CreateGroupInviteLinkRequest;
import java.util.List;
import java.util.UUID;

/**
 * Service contract for tokenized Group Invitation Link lifecycle management and redemption
 * ({@code GOP-50 / US-CHAT-V2-12}).
 */
public interface ChatGroupInviteService {

    ChatGroupInviteLinkResponse createInviteLink(
            UUID projectId, UUID groupId, CreateGroupInviteLinkRequest request, UUID actorId);

    List<ChatGroupInviteLinkResponse> listInviteLinks(UUID projectId, UUID groupId, UUID actorId);

    ChatGroupInviteLinkResponse revokeInviteLink(UUID projectId, UUID groupId, UUID linkId, UUID actorId);

    ChatGroupInvitePreviewResponse previewInviteByToken(String rawToken, UUID actorId);

    ChatRoomMemberResponse redeemInviteByToken(String rawToken, UUID actorId);
}
