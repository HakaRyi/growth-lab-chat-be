package com.go.go.chat.policy;

import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.project.enums.ProjectRole;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/**
 * Phase 0 fallback bean for {@link ChatAccessPolicy} so Phase 1 branches can wire and boot
 * Spring context independently before the full policy implementation is merged.
 */
@Component
@ConditionalOnMissingBean(ChatAccessPolicy.class)
public class StubChatAccessPolicy implements ChatAccessPolicy {

    @Override
    public void requireEnabledCaller(UUID callerAccountId) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public void requireEnabledDmTarget(UUID targetAccountId) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public ProjectRole requireProjectReadAccess(UUID projectId, UUID callerAccountId) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public ProjectRole requireProjectWriteAccess(UUID projectId, UUID callerAccountId) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public AuthorizedRoomContext requireRoomReadAccess(UUID roomId, UUID callerAccountId) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public AuthorizedRoomContext requireCanSendMessage(UUID roomId, UUID callerAccountId) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public AuthorizedRoomContext requireCanEditMessage(UUID roomId, ChatMessageDocument message, UUID callerAccountId) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public AuthorizedRoomContext requireCanRevokeMessage(UUID roomId, ChatMessageDocument message, UUID callerAccountId) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public AuthorizedRoomContext requireGroupAdmin(UUID projectId, UUID groupId, UUID callerAccountId, boolean requireWritable) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public AuthorizedRoomContext requireCanLeaveGroup(UUID projectId, UUID groupId, UUID callerAccountId) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public ProjectRole requireProjectOwnerForChannel(UUID projectId, UUID callerAccountId, boolean requireWritable) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public AuthorizedRoomContext requireCanAddChannelMember(UUID projectId, UUID channelId, UUID callerAccountId) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public AuthorizedRoomContext requireChannelMember(
            UUID projectId, UUID channelId, UUID callerAccountId, boolean requireWritable) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public AuthorizedRoomContext requireGlobalChannelMember(
            UUID channelId, UUID callerAccountId, boolean requireWritable) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public AuthorizedRoomContext requireGlobalChannelAdmin(
            UUID channelId, UUID callerAccountId, boolean requireWritable) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }
}
