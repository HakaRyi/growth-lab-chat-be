package com.go.go.chat.policy;

import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.project.enums.ProjectRole;
import java.util.UUID;

public interface ChatAccessPolicy {

    record AuthorizedRoomContext(
            ChatRoomDocument room,
            ChatRoomMemberDocument member,
            ProjectRole projectRole) {
    }

    void requireEnabledCaller(UUID callerAccountId);

    void requireEnabledDmTarget(UUID targetAccountId);

    ProjectRole requireProjectReadAccess(UUID projectId, UUID callerAccountId);

    ProjectRole requireProjectWriteAccess(UUID projectId, UUID callerAccountId);

    AuthorizedRoomContext requireRoomReadAccess(UUID roomId, UUID callerAccountId);

    AuthorizedRoomContext requireCanSendMessage(UUID roomId, UUID callerAccountId);

    AuthorizedRoomContext requireCanEditMessage(UUID roomId, ChatMessageDocument message, UUID callerAccountId);

    AuthorizedRoomContext requireCanRevokeMessage(UUID roomId, ChatMessageDocument message, UUID callerAccountId);

    AuthorizedRoomContext requireGroupAdmin(UUID projectId, UUID groupId, UUID callerAccountId, boolean requireWritable);

    AuthorizedRoomContext requireCanLeaveGroup(UUID projectId, UUID groupId, UUID callerAccountId);

    ProjectRole requireProjectOwnerForChannel(UUID projectId, UUID callerAccountId, boolean requireWritable);

    AuthorizedRoomContext requireCanAddChannelMember(UUID projectId, UUID channelId, UUID callerAccountId);

    AuthorizedRoomContext requireChannelMember(
            UUID projectId, UUID channelId, UUID callerAccountId, boolean requireWritable);

    AuthorizedRoomContext requireGlobalChannelMember(UUID channelId, UUID callerAccountId, boolean requireWritable);

    AuthorizedRoomContext requireGlobalChannelAdmin(UUID channelId, UUID callerAccountId, boolean requireWritable);
}
