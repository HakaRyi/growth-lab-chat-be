package com.go.go.chat.policy;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.common.ErrorCode;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.common.authorization.ProjectAccessService.ProjectAccessSnapshot;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.ResourceNotFoundException;
import com.go.go.project.enums.ProjectRole;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Channel-scoped authorization helper supporting Project Channels, Default Project Channels,
 * and Global Channels while keeping {@link StubChatAccessPolicy} untouched until {@code ChatAccessPolicyImpl}
 * is integrated across DM, Group, and Channel.
 */
@Component
@RequiredArgsConstructor
public class ChannelAccessPolicy {

    public record AuthorizedChannelContext(
            ChatRoomDocument room,
            ChatRoomMemberDocument member,
            ProjectRole projectRole,
            boolean projectArchived) {
    }

    private final AccountQueryService accountQueryService;
    private final ProjectAccessService projectAccessService;
    private final ChatRoomRepository roomRepository;
    private final ChatRoomMemberRepository memberRepository;

    public void requireEnabledCaller(UUID callerAccountId) {
        if (callerAccountId == null || !accountQueryService.isAccountEnabled(callerAccountId)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account is disabled or unavailable");
        }
    }

    public ProjectAccessSnapshot requireProjectReadAccess(UUID projectId, UUID callerAccountId) {
        requireEnabledCaller(callerAccountId);
        return projectAccessService.findProjectAccessSnapshot(projectId, callerAccountId)
                .orElseThrow(() -> new ResourceNotFoundException("Project or active membership was not found"));
    }

    public ProjectAccessSnapshot requireProjectOwnerForCreate(UUID projectId, UUID callerAccountId) {
        ProjectAccessSnapshot snapshot = requireProjectReadAccess(projectId, callerAccountId);
        if (snapshot.role() != ProjectRole.OWNER) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Only the project OWNER can manage project channels");
        }
        if (snapshot.projectArchived()) {
            throw new BusinessConflictException(ErrorCode.PROJECT_ARCHIVED, "Archived projects are read-only");
        }
        return snapshot;
    }

    public AuthorizedChannelContext requireProjectChannelMember(
            UUID projectId, UUID channelId, UUID callerAccountId, boolean requireWritable) {
        ProjectAccessSnapshot snapshot = requireProjectReadAccess(projectId, callerAccountId);
        ChatRoomDocument room = roomRepository
                .findByIdAndProjectIdAndRoomType(channelId, projectId, ChatRoomType.CHANNEL)
                .orElseThrow(() -> new ResourceNotFoundException("Channel was not found in this project"));
        ChatRoomMemberDocument member = requireActiveChannelMember(channelId, callerAccountId);

        if (requireWritable) {
            enforceWritableState(snapshot.projectArchived(), room, false);
        }
        return new AuthorizedChannelContext(room, member, snapshot.role(), snapshot.projectArchived());
    }

    public AuthorizedChannelContext requireProjectChannelOwner(
            UUID projectId,
            UUID channelId,
            UUID callerAccountId,
            boolean requireWritable,
            boolean allowArchivedChannel) {
        ProjectAccessSnapshot snapshot = requireProjectReadAccess(projectId, callerAccountId);
        ChatRoomDocument room = roomRepository
                .findByIdAndProjectIdAndRoomType(channelId, projectId, ChatRoomType.CHANNEL)
                .orElseThrow(() -> new ResourceNotFoundException("Channel was not found in this project"));
        ChatRoomMemberDocument member = requireActiveChannelMember(channelId, callerAccountId);

        if (snapshot.role() != ProjectRole.OWNER) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Only the project OWNER can perform this channel action");
        }
        if (requireWritable) {
            enforceWritableState(snapshot.projectArchived(), room, allowArchivedChannel);
        }
        return new AuthorizedChannelContext(room, member, snapshot.role(), snapshot.projectArchived());
    }

    public AuthorizedChannelContext requireProjectChannelManager(
            UUID projectId,
            UUID channelId,
            UUID callerAccountId,
            boolean requireWritable,
            boolean allowArchivedChannel) {
        ProjectAccessSnapshot snapshot = requireProjectReadAccess(projectId, callerAccountId);
        ChatRoomDocument room = roomRepository
                .findByIdAndProjectIdAndRoomType(channelId, projectId, ChatRoomType.CHANNEL)
                .orElseThrow(() -> new ResourceNotFoundException("Channel was not found in this project"));
        ChatRoomMemberDocument member = requireActiveChannelMember(channelId, callerAccountId);

        if (snapshot.role() != ProjectRole.OWNER && snapshot.role() != ProjectRole.ADMIN) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Only project OWNER or ADMIN can manage channel approvals");
        }
        if (requireWritable) {
            enforceWritableState(snapshot.projectArchived(), room, allowArchivedChannel);
        }
        return new AuthorizedChannelContext(room, member, snapshot.role(), snapshot.projectArchived());
    }

    public AuthorizedChannelContext requireGlobalChannelMember(
            UUID channelId, UUID callerAccountId, boolean requireWritable) {
        requireEnabledCaller(callerAccountId);
        ChatRoomDocument room = roomRepository
                .findByIdAndProjectIdIsNullAndRoomType(channelId, ChatRoomType.CHANNEL)
                .orElseThrow(() -> new ResourceNotFoundException("Global channel was not found"));
        ChatRoomMemberDocument member = requireActiveChannelMember(channelId, callerAccountId);

        if (requireWritable) {
            enforceWritableState(false, room, false);
        }
        return new AuthorizedChannelContext(room, member, null, false);
    }

    public AuthorizedChannelContext requireGlobalChannelAdmin(
            UUID channelId, UUID callerAccountId, boolean requireWritable, boolean allowArchivedChannel) {
        requireEnabledCaller(callerAccountId);
        ChatRoomDocument room = roomRepository
                .findByIdAndProjectIdIsNullAndRoomType(channelId, ChatRoomType.CHANNEL)
                .orElseThrow(() -> new ResourceNotFoundException("Global channel was not found"));
        ChatRoomMemberDocument member = requireActiveChannelMember(channelId, callerAccountId);

        if (member.getRoomRole() != ChatRoomRole.ADMIN) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Only a channel ADMIN can perform this action");
        }
        if (requireWritable) {
            enforceWritableState(false, room, allowArchivedChannel);
        }
        return new AuthorizedChannelContext(room, member, null, false);
    }

    private ChatRoomMemberDocument requireActiveChannelMember(UUID channelId, UUID callerAccountId) {
        return memberRepository
                .findByRoomIdAndAccountIdAndStatus(channelId, callerAccountId, ChatMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("Channel was not found or access denied"));
    }

    private static void enforceWritableState(
            boolean projectArchived, ChatRoomDocument room, boolean allowArchivedChannel) {
        if (projectArchived) {
            throw new BusinessConflictException(ErrorCode.PROJECT_ARCHIVED, "Archived projects are read-only");
        }
        if (!allowArchivedChannel && room.isArchived()) {
            throw new BusinessConflictException(ErrorCode.CHANNEL_ARCHIVED, "Archived channels are read-only");
        }
    }
}
