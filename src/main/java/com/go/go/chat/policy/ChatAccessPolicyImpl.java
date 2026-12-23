package com.go.go.chat.policy;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.entities.DirectKey;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.common.ErrorCode;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.common.authorization.ProjectAccessService.ProjectAccessSnapshot;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.MembershipForbiddenException;
import com.go.go.exception.ResourceNotFoundException;
import com.go.go.project.enums.ProjectRole;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Centralized authorization policy for Chat DM, Self-Chat, Group Chat, and Channel flows. */
@Component
public class ChatAccessPolicyImpl implements ChatAccessPolicy {

    private final AccountQueryService accountQueryService;
    private final ProjectAccessService projectAccessService;
    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;

    public ChatAccessPolicyImpl(
            AccountQueryService accountQueryService,
            ProjectAccessService projectAccessService,
            ChatRoomRepository chatRoomRepository,
            ChatRoomMemberRepository chatRoomMemberRepository) {
        this.accountQueryService = accountQueryService;
        this.projectAccessService = projectAccessService;
        this.chatRoomRepository = chatRoomRepository;
        this.chatRoomMemberRepository = chatRoomMemberRepository;
    }

    @Override
    public void requireEnabledCaller(UUID callerAccountId) {
        if (callerAccountId == null || !accountQueryService.isAccountEnabled(callerAccountId)) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Authenticated account is disabled or unavailable");
        }
    }

    @Override
    public void requireEnabledDmTarget(UUID targetAccountId) {
        if (targetAccountId == null || !accountQueryService.isAccountEnabled(targetAccountId)) {
            throw new ResourceNotFoundException(ErrorCode.ACCOUNT_NOT_FOUND, "Target account was not found");
        }
    }

    @Override
    public ProjectRole requireProjectReadAccess(UUID projectId, UUID callerAccountId) {
        return loadProjectAccessSnapshot(projectId, callerAccountId, "Project was not found").role();
    }

    @Override
    public ProjectRole requireProjectWriteAccess(UUID projectId, UUID callerAccountId) {
        ProjectAccessSnapshot snapshot =
                loadProjectAccessSnapshot(projectId, callerAccountId, "Project was not found");
        if (snapshot.projectArchived()) {
            throw new BusinessConflictException(ErrorCode.PROJECT_ARCHIVED, "Archived projects are read-only");
        }
        return snapshot.role();
    }

    @Override
    public AuthorizedRoomContext requireRoomReadAccess(UUID roomId, UUID callerAccountId) {
        return loadActiveMessagingRoomContext(roomId, callerAccountId).context();
    }

    @Override
    public AuthorizedRoomContext requireCanSendMessage(UUID roomId, UUID callerAccountId) {
        RoomAccessState state = loadActiveMessagingRoomContext(roomId, callerAccountId);
        ChatRoomDocument room = state.context().room();
        if (room.getRoomType() == ChatRoomType.CHANNEL) {
            throw new ResourceNotFoundException("Chat room was not found");
        }
        if (room.getRoomType() == ChatRoomType.DM) {
            requireEnabledDmPeerIfApplicable(room, callerAccountId);
        } else if (room.getRoomType() == ChatRoomType.GROUP) {
            requireWritableGroupForMessaging(room, state.projectArchived());
        }
        return state.context();
    }

    @Override
    public AuthorizedRoomContext requireCanEditMessage(
            UUID roomId, ChatMessageDocument message, UUID callerAccountId) {
        return requireActiveMessageAccess(
                roomId,
                message,
                callerAccountId,
                false,
                "Only the message author can edit this message",
                "Revoked messages cannot be edited");
    }

    @Override
    public AuthorizedRoomContext requireCanRevokeMessage(
            UUID roomId, ChatMessageDocument message, UUID callerAccountId) {
        return requireActiveMessageAccess(
                roomId,
                message,
                callerAccountId,
                true,
                "Cannot revoke another user's message",
                "Message has already been revoked");
    }

    @Override
    public AuthorizedRoomContext requireGroupAdmin(
            UUID projectId, UUID groupId, UUID callerAccountId, boolean requireWritable) {
        RoomAccessState state = loadScopedGroupContext(projectId, groupId, callerAccountId);
        if (requireWritable) {
            if (state.projectArchived()) {
                throw new BusinessConflictException(ErrorCode.PROJECT_ARCHIVED, "Archived projects are read-only");
            }
            if (state.context().room().isArchived()) {
                throw new BusinessConflictException(ErrorCode.GROUP_ARCHIVED, "Group chat is archived");
            }
        }
        if (state.context().member().getRoomRole() != ChatRoomRole.ADMIN) {
            throw new MembershipForbiddenException(
                    ErrorCode.PROJECT_ACCESS_DENIED, "Only Group Admin can perform this action");
        }
        return state.context();
    }

    @Override
    public AuthorizedRoomContext requireCanLeaveGroup(UUID projectId, UUID groupId, UUID callerAccountId) {
        RoomAccessState state = loadScopedGroupContext(projectId, groupId, callerAccountId);
        if (state.projectArchived()) {
            throw new BusinessConflictException(ErrorCode.PROJECT_ARCHIVED, "Archived projects are read-only");
        }
        if (state.context().room().isArchived()) {
            throw new BusinessConflictException(ErrorCode.GROUP_ARCHIVED, "Group chat is archived");
        }
        return state.context();
    }

    @Override
    public ProjectRole requireProjectOwnerForChannel(UUID projectId, UUID callerAccountId, boolean requireWritable) {
        ProjectAccessSnapshot snapshot = loadProjectAccessSnapshot(
                projectId, callerAccountId, "Project or active membership was not found");
        if (snapshot.role() != ProjectRole.OWNER) {
            throw new MembershipForbiddenException(
                    ErrorCode.PROJECT_ACCESS_DENIED, "Only the project OWNER can manage project channels");
        }
        if (requireWritable && snapshot.projectArchived()) {
            throw new BusinessConflictException(ErrorCode.PROJECT_ARCHIVED, "Archived projects are read-only");
        }
        return snapshot.role();
    }

    @Override
    public AuthorizedRoomContext requireCanAddChannelMember(
            UUID projectId, UUID channelId, UUID callerAccountId) {
        if (projectId == null) {
            return requireGlobalChannelAdmin(channelId, callerAccountId, true);
        }
        RoomAccessState state = loadScopedChannelContext(projectId, channelId, callerAccountId);
        if (state.context().projectRole() != ProjectRole.OWNER) {
            throw new MembershipForbiddenException(
                    ErrorCode.PROJECT_ACCESS_DENIED, "Only the project OWNER can perform this channel action");
        }
        requireWritableChannel(state.context().room(), state.projectArchived());
        return state.context();
    }

    @Override
    public AuthorizedRoomContext requireChannelMember(
            UUID projectId, UUID channelId, UUID callerAccountId, boolean requireWritable) {
        if (projectId == null) {
            throw new ResourceNotFoundException("Channel was not found in this project");
        }
        RoomAccessState state = loadScopedChannelContext(projectId, channelId, callerAccountId);
        if (requireWritable) {
            requireWritableChannel(state.context().room(), state.projectArchived());
        }
        return state.context();
    }

    @Override
    public AuthorizedRoomContext requireGlobalChannelMember(
            UUID channelId, UUID callerAccountId, boolean requireWritable) {
        RoomAccessState state = loadScopedChannelContext(null, channelId, callerAccountId);
        if (requireWritable) {
            requireWritableChannel(state.context().room(), false);
        }
        return state.context();
    }

    @Override
    public AuthorizedRoomContext requireGlobalChannelAdmin(
            UUID channelId, UUID callerAccountId, boolean requireWritable) {
        RoomAccessState state = loadScopedChannelContext(null, channelId, callerAccountId);
        if (state.context().member().getRoomRole() != ChatRoomRole.ADMIN) {
            throw new MembershipForbiddenException(
                    ErrorCode.PROJECT_ACCESS_DENIED, "Only a channel ADMIN can perform this action");
        }
        if (requireWritable) {
            requireWritableChannel(state.context().room(), false);
        }
        return state.context();
    }

    private ProjectAccessSnapshot loadProjectAccessSnapshot(
            UUID projectId, UUID callerAccountId, String notFoundMessage) {
        requireEnabledCaller(callerAccountId);
        if (projectId == null) {
            throw new ResourceNotFoundException(notFoundMessage);
        }
        return projectAccessService
                .findProjectAccessSnapshot(projectId, callerAccountId)
                .orElseThrow(() -> new ResourceNotFoundException(notFoundMessage));
    }

    private RoomAccessState loadActiveMessagingRoomContext(UUID roomId, UUID callerAccountId) {
        requireEnabledCaller(callerAccountId);
        if (roomId == null) {
            throw new ResourceNotFoundException("Chat room was not found");
        }
        ChatRoomDocument room = chatRoomRepository
                .findById(roomId)
                .orElseThrow(() -> new ResourceNotFoundException("Chat room was not found"));
        if (room.getRoomType() != ChatRoomType.DM
                && room.getRoomType() != ChatRoomType.GROUP
                && room.getRoomType() != ChatRoomType.CHANNEL) {
            throw new ResourceNotFoundException("Chat room was not found");
        }

        ProjectRole projectRole = null;
        boolean projectArchived = false;
        if ((room.getRoomType() == ChatRoomType.GROUP || room.getRoomType() == ChatRoomType.CHANNEL)
                && room.getProjectId() != null) {
            ProjectAccessSnapshot snapshot = projectAccessService
                    .findProjectAccessSnapshot(room.getProjectId(), callerAccountId)
                    .orElseThrow(() -> new ResourceNotFoundException("Chat room was not found"));
            projectRole = snapshot.role();
            projectArchived = snapshot.projectArchived();
        }

        ChatRoomMemberDocument member = chatRoomMemberRepository
                .findByRoomIdAndAccountIdAndStatus(roomId, callerAccountId, ChatMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("Chat room was not found"));
        return new RoomAccessState(new AuthorizedRoomContext(room, member, projectRole), projectArchived);
    }

    private RoomAccessState loadScopedChannelContext(UUID projectId, UUID channelId, UUID callerAccountId) {
        requireEnabledCaller(callerAccountId);
        String notFoundMessage = projectId != null
                ? "Channel was not found in this project"
                : "Global channel was not found";
        if (channelId == null) {
            throw new ResourceNotFoundException(notFoundMessage);
        }

        ProjectRole projectRole = null;
        boolean projectArchived = false;
        ChatRoomDocument room;
        if (projectId != null) {
            ProjectAccessSnapshot snapshot = loadProjectAccessSnapshot(
                    projectId, callerAccountId, "Project or active membership was not found");
            projectRole = snapshot.role();
            projectArchived = snapshot.projectArchived();
            room = chatRoomRepository
                    .findByIdAndProjectIdAndRoomType(channelId, projectId, ChatRoomType.CHANNEL)
                    .orElseThrow(() -> new ResourceNotFoundException(notFoundMessage));
        } else {
            room = chatRoomRepository
                    .findByIdAndProjectIdIsNullAndRoomType(channelId, ChatRoomType.CHANNEL)
                    .orElseThrow(() -> new ResourceNotFoundException(notFoundMessage));
        }

        ChatRoomMemberDocument member = chatRoomMemberRepository
                .findByRoomIdAndAccountIdAndStatus(channelId, callerAccountId, ChatMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("Channel was not found or access denied"));
        return new RoomAccessState(new AuthorizedRoomContext(room, member, projectRole), projectArchived);
    }

    private void requireWritableChannel(ChatRoomDocument room, boolean projectArchived) {
        if (projectArchived) {
            throw new BusinessConflictException(ErrorCode.PROJECT_ARCHIVED, "Archived projects are read-only");
        }
        if (room.isArchived()) {
            throw new BusinessConflictException(ErrorCode.CHANNEL_ARCHIVED, "Archived channels are read-only");
        }
    }

    private RoomAccessState loadScopedGroupContext(UUID projectId, UUID groupId, UUID callerAccountId) {
        requireEnabledCaller(callerAccountId);
        if (groupId == null) {
            throw new ResourceNotFoundException("Group chat was not found");
        }
        ChatRoomDocument room = chatRoomRepository
                .findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group chat was not found"));
        if (room.getRoomType() != ChatRoomType.GROUP || !Objects.equals(room.getProjectId(), projectId)) {
            throw new ResourceNotFoundException("Group chat was not found");
        }

        ProjectRole projectRole = null;
        boolean projectArchived = false;
        if (projectId != null) {
            ProjectAccessSnapshot snapshot = projectAccessService
                    .findProjectAccessSnapshot(projectId, callerAccountId)
                    .orElseThrow(() -> new ResourceNotFoundException("Group chat was not found"));
            projectRole = snapshot.role();
            projectArchived = snapshot.projectArchived();
        }

        ChatRoomMemberDocument member = chatRoomMemberRepository
                .findByRoomIdAndAccountIdAndStatus(groupId, callerAccountId, ChatMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("Group chat was not found"));
        return new RoomAccessState(new AuthorizedRoomContext(room, member, projectRole), projectArchived);
    }

    private void requireWritableGroupForMessaging(ChatRoomDocument room, boolean projectArchived) {
        if (projectArchived) {
            throw new BusinessConflictException(ErrorCode.PROJECT_ARCHIVED, "Archived projects are read-only");
        }
        if (room.getStatus() == ChatRoomStatus.PENDING_ACTIVATION
                || room.getStatus() == ChatRoomStatus.SUSPENDED_MIN_MEMBERS) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT,
                    "Group chat requires at least 3 active members before messaging");
        }
        if (room.isArchived()) {
            throw new BusinessConflictException(ErrorCode.GROUP_ARCHIVED, "Group chat is archived");
        }
    }

    private AuthorizedRoomContext requireActiveMessageAccess(
            UUID roomId,
            ChatMessageDocument message,
            UUID callerAccountId,
            boolean allowGroupAdminOverride,
            String forbiddenMessage,
            String revokedMessage) {
        // Order: 401 caller disabled -> 404 non-member/missing room -> 404 disabled DM peer / 409 room lock
        // -> 404 missing or hidden (visibleFromSeq) message -> 403 non-author -> 409 revoked.
        AuthorizedRoomContext context = requireCanSendMessage(roomId, callerAccountId);
        if (message == null || !roomId.equals(message.getRoomId())) {
            throw new ResourceNotFoundException("Chat message was not found");
        }
        Long visibleFromSeq = context.member().getVisibleFromSeq();
        if (visibleFromSeq != null && message.getSeq() <= visibleFromSeq) {
            throw new ResourceNotFoundException("Chat message was not found");
        }
        boolean isAuthor = callerAccountId.equals(message.getSenderAccountId());
        boolean isGroupAdmin = allowGroupAdminOverride
                && context.room().getRoomType() == ChatRoomType.GROUP
                && context.member().getRoomRole() == ChatRoomRole.ADMIN;
        if (!isAuthor && !isGroupAdmin) {
            throw new MembershipForbiddenException(ErrorCode.PROJECT_ACCESS_DENIED, forbiddenMessage);
        }
        if (message.isRevoked()) {
            throw new BusinessConflictException(ErrorCode.MESSAGE_ALREADY_REVOKED, revokedMessage);
        }
        return context;
    }

    private void requireEnabledDmPeerIfApplicable(ChatRoomDocument room, UUID callerAccountId) {
        resolveDmPeerAccountId(room, callerAccountId).ifPresent(this::requireEnabledDmTarget);
    }

    private Optional<UUID> resolveDmPeerAccountId(ChatRoomDocument room, UUID callerAccountId) {
        Optional<DirectKey> parsedKey = room.parsedDirectKey();
        if (parsedKey.isPresent()) {
            return parsedKey.get().peerOf(callerAccountId);
        }
        return chatRoomMemberRepository
                .findByRoomIdAndStatusOrderByJoinedAtAsc(room.getId(), ChatMemberStatus.ACTIVE)
                .stream()
                .map(ChatRoomMemberDocument::getAccountId)
                .filter(accountId -> accountId != null && !accountId.equals(callerAccountId))
                .findFirst();
    }

    private record RoomAccessState(AuthorizedRoomContext context, boolean projectArchived) {
    }
}
