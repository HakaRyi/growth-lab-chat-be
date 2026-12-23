package com.go.go.chat.service;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatGroupProperties;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatRoomLastActivityResponse;
import com.go.go.chat.contract.ChatNotificationRequestedEvent;
import com.go.go.chat.contract.ChatRoomMetadataChangedEvent;
import com.go.go.chat.contract.ChatRoomSummaryResponse;
import com.go.go.chat.dto.ChatGroupAdminTransferRequest;
import com.go.go.chat.dto.ChatGroupCreateRequest;
import com.go.go.chat.dto.ChatGroupDetailResponse;
import com.go.go.chat.dto.ChatGroupJoinPreviewResponse;
import com.go.go.chat.dto.ChatGroupUpdateRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest.JoinDecision;
import com.go.go.chat.dto.ChatJoinRequestResponse;
import com.go.go.chat.dto.ChatRoomAddMemberRequest;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.enums.ChatSystemEventType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.chat.websocket.ChatSessionRegistry;
import com.go.go.common.ErrorCode;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.exception.AppException;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.MembershipForbiddenException;
import com.go.go.exception.ResourceNotFoundException;
import com.go.go.project.enums.ProjectRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * Business logic for Project-scoped, Default Project, and Global Group Chat (F02 / GOP-18..22).
 */
@Slf4j
@Service
public class ChatGroupServiceImpl implements ChatGroupService {

    static final int MIN_GROUP_MEMBERS = 3;
    private static final int DEFAULT_MAX_NAME_LENGTH = 120;
    private static final int DEFAULT_MAX_DESCRIPTION_LENGTH = 500;

    private final ChatRoomRepository roomRepository;
    private final ChatRoomMemberRepository memberRepository;
    private final ChatAccessPolicy chatAccessPolicy;
    private final ProjectAccessService projectAccessService;
    private final AccountQueryService accountQueryService;
    private final ChatRealtimePublisher realtimePublisher;
    private final ChatSessionRegistry sessionRegistry;
    private final ChatMetrics chatMetrics;
    private final ObjectProvider<ChatMessageService> chatMessageServiceProvider;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final ObjectProvider<ChatAttachmentService> chatAttachmentServiceProvider;
    private final ObjectProvider<ChatGroupProperties> chatGroupPropertiesProvider;
    private final ObjectProvider<ChatRoomMetadataCacheService> roomMetadataCacheServiceProvider;

    public ChatGroupServiceImpl(
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatAccessPolicy chatAccessPolicy,
            ProjectAccessService projectAccessService,
            AccountQueryService accountQueryService,
            ChatRealtimePublisher realtimePublisher,
            ChatSessionRegistry sessionRegistry,
            ChatMetrics chatMetrics) {
        this(
                roomRepository,
                memberRepository,
                chatAccessPolicy,
                projectAccessService,
                accountQueryService,
                realtimePublisher,
                sessionRegistry,
                chatMetrics,
                null,
                null,
                null,
                null,
                null);
    }

    public ChatGroupServiceImpl(
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatAccessPolicy chatAccessPolicy,
            ProjectAccessService projectAccessService,
            AccountQueryService accountQueryService,
            ChatRealtimePublisher realtimePublisher,
            ChatSessionRegistry sessionRegistry,
            ChatMetrics chatMetrics,
            ObjectProvider<ChatMessageService> chatMessageServiceProvider) {
        this(
                roomRepository,
                memberRepository,
                chatAccessPolicy,
                projectAccessService,
                accountQueryService,
                realtimePublisher,
                sessionRegistry,
                chatMetrics,
                chatMessageServiceProvider,
                null,
                null,
                null,
                null);
    }

    public ChatGroupServiceImpl(
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatAccessPolicy chatAccessPolicy,
            ProjectAccessService projectAccessService,
            AccountQueryService accountQueryService,
            ChatRealtimePublisher realtimePublisher,
            ChatSessionRegistry sessionRegistry,
            ChatMetrics chatMetrics,
            ObjectProvider<ChatMessageService> chatMessageServiceProvider,
            ApplicationEventPublisher applicationEventPublisher) {
        this(
                roomRepository,
                memberRepository,
                chatAccessPolicy,
                projectAccessService,
                accountQueryService,
                realtimePublisher,
                sessionRegistry,
                chatMetrics,
                chatMessageServiceProvider,
                applicationEventPublisher,
                null,
                null,
                null);
    }

    public ChatGroupServiceImpl(
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatAccessPolicy chatAccessPolicy,
            ProjectAccessService projectAccessService,
            AccountQueryService accountQueryService,
            ChatRealtimePublisher realtimePublisher,
            ChatSessionRegistry sessionRegistry,
            ChatMetrics chatMetrics,
            ObjectProvider<ChatMessageService> chatMessageServiceProvider,
            ApplicationEventPublisher applicationEventPublisher,
            ObjectProvider<ChatAttachmentService> chatAttachmentServiceProvider,
            ObjectProvider<ChatGroupProperties> chatGroupPropertiesProvider) {
        this(
                roomRepository,
                memberRepository,
                chatAccessPolicy,
                projectAccessService,
                accountQueryService,
                realtimePublisher,
                sessionRegistry,
                chatMetrics,
                chatMessageServiceProvider,
                applicationEventPublisher,
                chatAttachmentServiceProvider,
                chatGroupPropertiesProvider,
                null);
    }

    @Autowired
    public ChatGroupServiceImpl(
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatAccessPolicy chatAccessPolicy,
            ProjectAccessService projectAccessService,
            AccountQueryService accountQueryService,
            ChatRealtimePublisher realtimePublisher,
            ChatSessionRegistry sessionRegistry,
            ChatMetrics chatMetrics,
            ObjectProvider<ChatMessageService> chatMessageServiceProvider,
            ApplicationEventPublisher applicationEventPublisher,
            ObjectProvider<ChatAttachmentService> chatAttachmentServiceProvider,
            ObjectProvider<ChatGroupProperties> chatGroupPropertiesProvider,
            ObjectProvider<ChatRoomMetadataCacheService> roomMetadataCacheServiceProvider) {
        this.roomRepository = roomRepository;
        this.memberRepository = memberRepository;
        this.chatAccessPolicy = chatAccessPolicy;
        this.projectAccessService = projectAccessService;
        this.accountQueryService = accountQueryService;
        this.realtimePublisher = realtimePublisher;
        this.sessionRegistry = sessionRegistry;
        this.chatMetrics = chatMetrics;
        this.chatMessageServiceProvider = chatMessageServiceProvider;
        this.applicationEventPublisher = applicationEventPublisher;
        this.chatAttachmentServiceProvider = chatAttachmentServiceProvider;
        this.chatGroupPropertiesProvider = chatGroupPropertiesProvider;
        this.roomMetadataCacheServiceProvider = roomMetadataCacheServiceProvider;
    }

    @Override
    public GroupCreateResult createGroup(
            UUID projectId, ChatGroupCreateRequest request, String idempotencyKey, UUID actorId) {
        ProjectRole callerRole = projectId != null
                ? chatAccessPolicy.requireProjectWriteAccess(projectId, actorId)
                : requireEnabledCaller(actorId);

        String normalizedKey = normalizeOptionalText(idempotencyKey);
        if (normalizedKey != null) {
            Optional<GroupCreateResult> replay =
                    tryIdempotentReplay(projectId, actorId, normalizedKey, callerRole);
            if (replay.isPresent()) {
                return replay.get();
            }
        }

        String normalizedName = request.name() != null ? request.name().trim() : "";
        if (normalizedName.isEmpty()) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Group name must not be blank");
        }
        String normalizedDesc = normalizeOptionalText(request.description());

        Set<UUID> candidateMemberIds = new LinkedHashSet<>();
        if (request.memberAccountIds() != null) {
            request.memberAccountIds().stream()
                    .filter(id -> id != null && !id.equals(actorId))
                    .forEach(candidateMemberIds::add);
        }

        int totalMembers = 1 + candidateMemberIds.size();
        if (totalMembers < MIN_GROUP_MEMBERS) {
            throw new AppException(
                    ErrorCode.VALIDATION_FAILED,
                    "Group chat requires at least 3 active members including the creator");
        }

        Map<UUID, AccountSummary> preloadedSummaries = Map.of();
        if (projectId != null) {
            Set<UUID> activeProjectMembers =
                    projectAccessService.findActiveMemberAccountIds(projectId, candidateMemberIds);
            if (!activeProjectMembers.containsAll(candidateMemberIds)) {
                throw new AppException(
                        ErrorCode.ACCOUNT_NOT_ELIGIBLE,
                        "All initial group members must be active enabled members of this project");
            }
        } else {
            preloadedSummaries = fetchSummaries(new ArrayList<>(candidateMemberIds));
            for (UUID memberId : candidateMemberIds) {
                AccountSummary summary = preloadedSummaries.get(memberId);
                if (summary == null || !summary.enabled()) {
                    throw new AppException(
                            ErrorCode.ACCOUNT_NOT_ELIGIBLE,
                            "All initial global group members must be active enabled Go accounts");
                }
            }
        }

        Instant now = Instant.now();
        UUID roomId = UUID.randomUUID();

        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setRoomType(ChatRoomType.GROUP);
        room.setProjectId(projectId);
        room.setDefault(false);
        room.setStatus(ChatRoomStatus.ACTIVE);
        room.setName(normalizedName);
        room.setDescription(normalizedDesc);
        room.setRequireApproval(request.requireApproval());
        room.setLastSeq(0L);
        room.setIdempotencyKey(normalizedKey);
        room.setCreatedBy(actorId);
        room.setCreatedAt(now);
        room.setUpdatedAt(now);

        try {
            saveRoom(room, "create_group");
        } catch (DuplicateKeyException ex) {
            if (normalizedKey != null) {
                Optional<GroupCreateResult> replay =
                        tryIdempotentReplay(projectId, actorId, normalizedKey, callerRole);
                if (replay.isPresent()) {
                    return replay.get();
                }
            }
            throw ex;
        }

        List<ChatRoomMemberDocument> members = new ArrayList<>(totalMembers);
        members.add(newActiveMember(roomId, projectId, actorId, ChatRoomRole.ADMIN, actorId, actorId, 0L, now));
        for (UUID memberId : candidateMemberIds) {
            members.add(newActiveMember(roomId, projectId, memberId, ChatRoomRole.MEMBER, actorId, actorId, 0L, now));
        }
        saveMembers(members, "create_group_members");

        Map<UUID, AccountSummary> summaries = preloadedSummaries.containsKey(actorId)
                ? preloadedSummaries
                : fetchSummaries(members.stream().map(ChatRoomMemberDocument::getAccountId).toList());

        List<ChatRoomMemberResponse> memberResponses = members.stream()
                .map(m -> toMemberResponse(m, summaries.get(m.getAccountId()), actorId, callerRole))
                .toList();

        for (ChatRoomMemberResponse memberResp : memberResponses) {
            ChatEventPayload payload = new ChatEventPayload(
                    ChatEventType.MEMBER_ADDED,
                    roomId,
                    projectId,
                    now,
                    Map.of(
                            "accountId", memberResp.accountId(),
                            "roomRole", memberResp.roomRole()));
            realtimePublisher.publishToRoom(roomId, projectId, payload);
            if (!Objects.equals(memberResp.accountId(), actorId)) {
                realtimePublisher.publishToUser(memberResp.accountId(), payload);
            }
        }

        log.info("Created group chat room={} project={} creator={} members={}",
                roomId, projectId, actorId, members.size());
        return new GroupCreateResult(toGroupDetailResponse(room, 0L, memberResponses), true);
    }

    @Override
    public ChatRoomPageResponse<ChatRoomSummaryResponse> listMyGroups(
            UUID projectId, boolean archived, int page, int size, UUID actorId) {
        if (projectId != null) {
            chatAccessPolicy.requireProjectReadAccess(projectId, actorId);
        } else {
            chatAccessPolicy.requireEnabledCaller(actorId);
        }

        int safePage = Math.max(0, page);
        int safeSize = Math.min(50, Math.max(1, size));

        List<ChatRoomMemberDocument> activeMemberships = projectId != null
                ? memberRepository.findByAccountIdAndStatusAndProjectId(actorId, ChatMemberStatus.ACTIVE, projectId)
                : memberRepository.findByAccountIdAndStatus(actorId, ChatMemberStatus.ACTIVE).stream()
                        .filter(m -> m.getProjectId() == null)
                        .toList();

        Map<UUID, ChatRoomMemberDocument> activeMembershipsByRoom = activeMemberships.stream()
                .collect(Collectors.toMap(ChatRoomMemberDocument::getRoomId, Function.identity(), (a, b) -> a));

        if (activeMembershipsByRoom.isEmpty()) {
            return new ChatRoomPageResponse<>(List.of(), safePage, safeSize, 0L, 0, true, true);
        }

        List<ChatRoomDocument> candidateRooms;
        if (projectId != null) {
            candidateRooms = archived
                    ? roomRepository.findByProjectIdAndRoomTypeAndArchivedAtIsNotNullOrderByUpdatedAtDesc(
                            projectId, ChatRoomType.GROUP)
                    : roomRepository.findByProjectIdAndRoomTypeAndArchivedAtIsNullOrderByUpdatedAtDesc(
                            projectId, ChatRoomType.GROUP);
        } else {
            Set<UUID> roomIds = activeMembershipsByRoom.keySet();
            candidateRooms = archived
                    ? roomRepository.findByIdInAndProjectIdIsNullAndRoomTypeAndArchivedAtIsNotNullOrderByUpdatedAtDesc(
                            roomIds, ChatRoomType.GROUP)
                    : roomRepository.findByIdInAndProjectIdIsNullAndRoomTypeAndArchivedAtIsNullOrderByUpdatedAtDesc(
                            roomIds, ChatRoomType.GROUP);
        }

        List<ChatRoomDocument> matchedRooms = candidateRooms.stream()
                .filter(room -> activeMembershipsByRoom.containsKey(room.getId()))
                .toList();

        long totalElements = matchedRooms.size();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        int fromIndex = Math.min(safePage * safeSize, matchedRooms.size());
        int toIndex = Math.min(fromIndex + safeSize, matchedRooms.size());
        List<ChatRoomDocument> pageRooms = matchedRooms.subList(fromIndex, toIndex);
        Set<UUID> lastActivitySenderIds = ChatLastActivityService.collectLastActivitySenderIds(pageRooms);
        Map<UUID, AccountSummary> senderSummaries = lastActivitySenderIds.isEmpty()
                ? Map.of()
                : accountQueryService.findAccountSummariesByIds(lastActivitySenderIds);
        Map<UUID, String> roomAvatarUrls = resolveAvatarUrls(pageRooms);

        List<ChatRoomSummaryResponse> pageItems = pageRooms.stream()
                .map(room -> {
                    ChatRoomMemberDocument member = activeMembershipsByRoom.get(room.getId());
                    long lastRead = member.getLastReadSeq();
                    long unread = member.computeUnreadCount(room.getLastSeq());
                    return new ChatRoomSummaryResponse(
                            room.getId(),
                            room.getRoomType().name(),
                            room.getProjectId(),
                            room.isDefault(),
                            room.getName(),
                            room.getLastSeq(),
                            lastRead,
                            unread,
                            room.isArchived(),
                            room.getUpdatedAt(),
                            ChatLastActivityService.toLastActivityResponse(
                                    room.getLastActivity(), senderSummaries),
                            member.isMuted(),
                            roomAvatarUrls.get(room.getId()));
                })
                .toList();
        boolean isLast = totalPages == 0 || (safePage + 1 >= totalPages);

        return new ChatRoomPageResponse<>(
                pageItems, safePage, safeSize, totalElements, totalPages, safePage == 0, isLast);
    }

    @Override
    public ChatGroupDetailResponse getGroupDetail(UUID projectId, UUID groupId, UUID actorId) {
        AuthorizedRoomContext context = authorizeGroupAccess(projectId, groupId, actorId, false, false);
        ChatRoomDocument roomWithCachedMetadata = loadRoomWithCache(context.room());
        return buildDetailForMember(roomWithCachedMetadata, context.member(), actorId, context.projectRole());
    }

    private ChatRoomDocument loadRoomWithCache(ChatRoomDocument authoritativeRoom) {
        ChatRoomMetadataCacheService cacheService = roomMetadataCacheServiceProvider != null
                ? roomMetadataCacheServiceProvider.getIfAvailable()
                : null;
        return cacheService != null ? cacheService.loadWithCachedDisplayMetadata(authoritativeRoom) : authoritativeRoom;
    }

    @Override
    public ChatGroupDetailResponse updateGroup(
            UUID projectId, UUID groupId, ChatGroupUpdateRequest request, UUID actorId) {
        AuthorizedRoomContext context = authorizeGroupAccess(projectId, groupId, actorId, true, true);
        ChatRoomDocument room = context.room();

        boolean profileFieldRequested = request.name() != null
                || request.description() != null
                || request.avatarAttachmentId() != null
                || Boolean.TRUE.equals(request.removeAvatar());
        if (room.isDefault() && profileFieldRequested && !isDefaultGroupProfileEditAllowed()) {
            throw new MembershipForbiddenException(
                    ErrorCode.PROJECT_ACCESS_DENIED,
                    "Default project group profile updates are disabled by policy");
        }

        if (request.name() != null) {
            String trimmedName = request.name().trim();
            if (trimmedName.isEmpty() || trimmedName.length() > resolveMaxNameLength()) {
                throw new AppException(
                        ErrorCode.VALIDATION_FAILED,
                        "Group name must be between 1 and " + resolveMaxNameLength() + " characters");
            }
            room.setName(trimmedName);
        }
        if (request.description() != null) {
            String normalizedDescription = normalizeOptionalText(request.description());
            if (normalizedDescription != null && normalizedDescription.length() > resolveMaxDescriptionLength()) {
                throw new AppException(
                        ErrorCode.VALIDATION_FAILED,
                        "Group description must not exceed " + resolveMaxDescriptionLength() + " characters");
            }
            room.setDescription(normalizedDescription);
        }
        if (request.requireApproval() != null) {
            room.setRequireApproval(request.requireApproval());
        }

        applyAvatarUpdate(groupId, actorId, request, room);

        Instant now = Instant.now();
        room.setUpdatedAt(now);
        saveRoom(room, "update_group");

        ChatGroupDetailResponse updatedDetail =
                buildDetailForMember(room, context.member(), actorId, context.projectRole());
        publishGroupUpdated(room, updatedDetail.avatarUrl(), actorId, now);
        return updatedDetail;
    }

    @Override
    public ChatRoomMemberResponse addMember(
            UUID projectId, UUID groupId, ChatRoomAddMemberRequest request, UUID actorId) {
        AuthorizedRoomContext context = authorizeGroupAccess(projectId, groupId, actorId, true, false);
        ChatRoomDocument room = context.room();

        UUID targetId = request.accountId();
        AccountSummary targetSummary = validateCandidateAccount(projectId, targetId);

        Instant now = Instant.now();
        ChatRoomMemberDocument member = upsertJoinMembership(room, projectId, targetId, actorId, now);
        if (member.getStatus() == ChatMemberStatus.ACTIVE) {
            recordGroupSystemEvent(groupId, projectId, actorId, ChatSystemEventType.MEMBER_ADDED, targetId, now);
        }

        AccountSummary summary = targetSummary != null
                ? targetSummary
                : accountQueryService.findEnabledAccount(targetId).orElse(null);
        return toMemberResponse(member, summary, actorId, context.projectRole());
    }

    @Override
    public ChatGroupJoinPreviewResponse getJoinPreview(UUID projectId, UUID groupId, UUID actorId) {
        if (projectId != null) {
            chatAccessPolicy.requireProjectReadAccess(projectId, actorId);
        } else {
            chatAccessPolicy.requireEnabledCaller(actorId);
        }
        ChatRoomDocument room = loadGroupRoomInScope(projectId, groupId);
        int activeMemberCount = (int) memberRepository.countByRoomIdAndStatus(groupId, ChatMemberStatus.ACTIVE);
        String membershipStatus = memberRepository
                .findByRoomIdAndAccountId(groupId, actorId)
                .map(m -> m.getStatus().name())
                .orElse("NONE");
        return new ChatGroupJoinPreviewResponse(
                room.getId(),
                room.getProjectId(),
                room.getName(),
                room.getDescription(),
                activeMemberCount,
                room.isRequireApproval(),
                room.isArchived(),
                room.isDefault(),
                membershipStatus,
                resolveAvatarUrl(room));
    }

    @Override
    public ChatRoomMemberResponse joinGroupByLink(UUID projectId, UUID groupId, UUID actorId) {
        ProjectRole projectRole = projectId != null
                ? chatAccessPolicy.requireProjectReadAccess(projectId, actorId)
                : requireEnabledCaller(actorId);

        ChatRoomDocument room = loadGroupRoomInScope(projectId, groupId);
        if (room.isDefault()) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Default project groups sync automatically with project membership");
        }
        if (room.isArchived()) {
            throw new BusinessConflictException(ErrorCode.GROUP_ARCHIVED, "Group chat is archived");
        }

        Instant now = Instant.now();
        ChatRoomMemberDocument member = upsertJoinMembership(room, projectId, actorId, actorId, now);
        if (member.getStatus() == ChatMemberStatus.ACTIVE) {
            recordGroupSystemEvent(groupId, projectId, actorId, ChatSystemEventType.MEMBER_JOINED_BY_LINK, actorId, now);
        }
        AccountSummary summary = accountQueryService.findEnabledAccount(actorId).orElse(null);
        return toMemberResponse(member, summary, actorId, projectRole);
    }

    private ChatRoomDocument loadGroupRoomInScope(UUID projectId, UUID groupId) {
        if (projectId == null) {
            return roomRepository
                    .findByIdAndProjectIdIsNullAndRoomType(groupId, ChatRoomType.GROUP)
                    .orElseThrow(() -> new ResourceNotFoundException("Global group chat not found"));
        }
        ChatRoomDocument room = roomRepository
                .findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group chat not found in project"));
        return requireProjectGroupRoom(room, projectId);
    }

    private ChatRoomMemberDocument upsertJoinMembership(
            ChatRoomDocument room, UUID projectId, UUID targetId, UUID addedBy, Instant now) {
        UUID groupId = room.getId();
        ChatRoomMemberDocument existing = memberRepository.findByRoomIdAndAccountId(groupId, targetId).orElse(null);
        ChatRoomMemberDocument member;
        if (existing != null) {
            if (existing.getStatus() == ChatMemberStatus.ACTIVE) {
                throw new BusinessConflictException(
                        ErrorCode.MEMBERSHIP_ALREADY_EXISTS,
                        "Account is already an active member of this group");
            }
            if (existing.getStatus() == ChatMemberStatus.PENDING_APPROVAL) {
                throw new BusinessConflictException(
                        ErrorCode.RESOURCE_CONFLICT,
                        "A join request is already pending approval for this account");
            }
            member = existing;
        } else {
            member = new ChatRoomMemberDocument();
            member.setId(UUID.randomUUID());
            member.setRoomId(groupId);
            member.setProjectId(projectId);
            member.setAccountId(targetId);
        }

        boolean pendingApproval = room.isRequireApproval();
        member.setRoomRole(ChatRoomRole.MEMBER);
        member.setAddedBy(addedBy);
        member.setRemovedAt(null);
        member.setRemovedBy(null);
        member.setLastReadSeq(room.getLastSeq());
        member.setJoinedAt(now);
        // Active group members always retain full history visibility across joins/re-joins (D03 = B)
        member.setVisibleFromSeq(null);

        if (pendingApproval) {
            member.setStatus(ChatMemberStatus.PENDING_APPROVAL);
            member.setApprovedBy(null);
            saveMember(member, "add_group_join_request");
            notifyActiveAdminsOfJoinRequest(
                    groupId, projectId, room.getName(), member.getId(), targetId, addedBy, now);
        } else {
            member.setStatus(ChatMemberStatus.ACTIVE);
            member.setApprovedBy(addedBy);
            saveMember(member, "add_group_member");
            reactivateDefaultGroupIfEligible(room, now);
            publishMemberAdded(groupId, projectId, targetId, ChatRoomRole.MEMBER, now);
        }
        return member;
    }

    @Override
    public List<ChatJoinRequestResponse> listJoinRequests(UUID projectId, UUID groupId, UUID actorId) {
        authorizeGroupAccess(projectId, groupId, actorId, false, true);

        List<ChatRoomMemberDocument> pending =
                memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupId, ChatMemberStatus.PENDING_APPROVAL);
        if (pending.isEmpty()) {
            return List.of();
        }
        Map<UUID, AccountSummary> summaries = fetchSummaries(
                pending.stream().map(ChatRoomMemberDocument::getAccountId).toList());

        return pending.stream()
                .map(req -> {
                    AccountSummary s = summaries.get(req.getAccountId());
                    return new ChatJoinRequestResponse(
                            req.getId(),
                            req.getRoomId(),
                            req.getAccountId(),
                            s != null ? s.displayName() : null,
                            s != null ? s.avatarUrl() : null,
                            req.getAddedBy(),
                            req.getJoinedAt());
                })
                .toList();
    }

    @Override
    public ChatRoomMemberResponse handleJoinRequest(
            UUID projectId,
            UUID groupId,
            UUID requestId,
            ChatJoinRequestDecisionRequest decision,
            UUID actorId) {
        AuthorizedRoomContext context = authorizeGroupAccess(projectId, groupId, actorId, true, true);
        ChatRoomDocument room = context.room();

        ChatRoomMemberDocument member = memberRepository
                .findById(requestId)
                .filter(m -> Objects.equals(m.getRoomId(), groupId)
                        && m.getStatus() == ChatMemberStatus.PENDING_APPROVAL)
                .orElseThrow(() -> new ResourceNotFoundException("Pending join request not found"));

        Instant now = Instant.now();
        if (decision.decision() == JoinDecision.APPROVE) {
            member.setStatus(ChatMemberStatus.ACTIVE);
            member.setApprovedBy(actorId);
            member.setLastReadSeq(room.getLastSeq());
            member.setJoinedAt(now);
            member.setVisibleFromSeq(null);
            saveMember(member, "approve_join_request");
            reactivateDefaultGroupIfEligible(room, now);
            publishMemberAdded(groupId, projectId, member.getAccountId(), member.getRoomRole(), now);
            recordGroupSystemEvent(
                    groupId, projectId, actorId, ChatSystemEventType.MEMBER_APPROVED, member.getAccountId(), now);
        } else {
            member.setStatus(ChatMemberStatus.REMOVED);
            member.setRemovedAt(now);
            member.setRemovedBy(actorId);
            saveMember(member, "reject_join_request");
        }

        AccountSummary summary = accountQueryService.findEnabledAccount(member.getAccountId()).orElse(null);
        return toMemberResponse(member, summary, actorId, context.projectRole());
    }

    @Override
    public void removeMember(UUID projectId, UUID groupId, UUID targetAccountId, UUID actorId) {
        if (Objects.equals(targetAccountId, actorId)) {
            leaveGroup(projectId, groupId, actorId);
            return;
        }
        AuthorizedRoomContext context = authorizeGroupAccess(projectId, groupId, actorId, true, true);
        ChatRoomDocument room = context.room();

        if (room.isDefault()) {
            throw new MembershipForbiddenException(
                    ErrorCode.PROJECT_ACCESS_DENIED,
                    "Cannot manually remove active project members from the default project group");
        }

        ChatRoomMemberDocument target = memberRepository
                .findByRoomIdAndAccountId(groupId, targetAccountId)
                .filter(m -> m.getStatus() == ChatMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.MEMBERSHIP_NOT_FOUND, "Target member is not active in this group"));

        long activeBefore = memberRepository.countByRoomIdAndStatus(groupId, ChatMemberStatus.ACTIVE);
        if (activeBefore - 1 < MIN_GROUP_MEMBERS) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT,
                    "Group chat must keep at least 3 active members; archive the group instead");
        }

        Instant now = Instant.now();
        target.setStatus(ChatMemberStatus.REMOVED);
        target.setRemovedAt(now);
        target.setRemovedBy(actorId);
        saveMember(target, "remove_group_member");

        publishMemberRemovedAndRevoke(groupId, projectId, targetAccountId, now, "REMOVED_FROM_GROUP");
        recordGroupSystemEvent(groupId, projectId, actorId, ChatSystemEventType.MEMBER_REMOVED, targetAccountId, now);
    }

    @Override
    public ChatGroupDetailResponse transferAdmin(
            UUID projectId, UUID groupId, ChatGroupAdminTransferRequest request, UUID actorId) {
        AuthorizedRoomContext context = authorizeGroupAccess(projectId, groupId, actorId, true, true);
        ChatRoomDocument room = context.room();

        UUID newAdminId = request.newAdminAccountId();
        if (Objects.equals(newAdminId, actorId)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Cannot transfer admin role to yourself");
        }

        ChatRoomMemberDocument target = memberRepository
                .findByRoomIdAndAccountId(groupId, newAdminId)
                .filter(m -> m.getStatus() == ChatMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.MEMBERSHIP_NOT_FOUND, "Target account is not an active member of this group"));

        ChatRoomMemberDocument currentAdmin = context.member();
        Instant now = Instant.now();
        target.setRoomRole(ChatRoomRole.ADMIN);
        currentAdmin.setRoomRole(ChatRoomRole.MEMBER);
        saveMembers(List.of(target, currentAdmin), "transfer_group_admin");

        realtimePublisher.publishToRoom(
                groupId,
                projectId,
                new ChatEventPayload(
                        ChatEventType.GROUP_ADMIN_TRANSFERRED,
                        groupId,
                        projectId,
                        now,
                        Map.of(
                                "previousAdminAccountId", actorId,
                                "newAdminAccountId", newAdminId)));
        recordGroupSystemEvent(groupId, projectId, actorId, ChatSystemEventType.ADMIN_TRANSFERRED, newAdminId, now);

        return buildDetailForMember(room, currentAdmin, actorId, context.projectRole());
    }

    @Override
    public void leaveGroup(UUID projectId, UUID groupId, UUID actorId) {
        AuthorizedRoomContext context = authorizeGroupLeave(projectId, groupId, actorId);
        ChatRoomDocument room = context.room();
        ChatRoomMemberDocument self = context.member();

        if (room.isDefault()) {
            throw new MembershipForbiddenException(
                    ErrorCode.PROJECT_ACCESS_DENIED,
                    "Cannot manually leave the default project group while active in the project");
        }

        long activeBefore = memberRepository.countByRoomIdAndStatus(groupId, ChatMemberStatus.ACTIVE);
        long remainingAfter = activeBefore - 1;
        if (remainingAfter < MIN_GROUP_MEMBERS) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT,
                    "Group chat must keep at least 3 active members; archive the group instead");
        }
        if (self.getRoomRole() == ChatRoomRole.ADMIN) {
            long adminCount = memberRepository.countByRoomIdAndStatusAndRoomRole(
                    groupId, ChatMemberStatus.ACTIVE, ChatRoomRole.ADMIN);
            if (adminCount <= 1) {
                throw new AppException(
                        ErrorCode.ADMIN_TRANSFER_REQUIRED,
                        "Sole group admin must transfer admin role before leaving");
            }
        }

        Instant now = Instant.now();
        self.setStatus(ChatMemberStatus.REMOVED);
        self.setRemovedAt(now);
        self.setRemovedBy(actorId);
        saveMember(self, "leave_group");

        publishMemberRemovedAndRevoke(groupId, projectId, actorId, now, "LEFT_GROUP");
        recordGroupSystemEvent(groupId, projectId, actorId, ChatSystemEventType.MEMBER_LEFT, actorId, now);
    }

    @Override
    public ChatGroupDetailResponse archiveGroup(UUID projectId, UUID groupId, UUID actorId) {
        AuthorizedRoomContext context = authorizeGroupAccess(projectId, groupId, actorId, false, true);
        ChatRoomDocument room = context.room();

        if (projectId != null) {
            chatAccessPolicy.requireProjectWriteAccess(projectId, actorId);
        }
        if (room.isDefault()) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Default project group cannot be archived independently");
        }
        if (!room.isArchived()) {
            Instant now = Instant.now();
            archiveRoom(room, actorId, now, "archive_group");
            recordGroupSystemEvent(groupId, projectId, actorId, ChatSystemEventType.GROUP_ARCHIVED, null, now);
        }
        return buildDetailForMember(room, context.member(), actorId, context.projectRole());
    }

    private Optional<GroupCreateResult> tryIdempotentReplay(
            UUID projectId, UUID actorId, String normalizedKey, ProjectRole callerRole) {
        Optional<ChatRoomDocument> existingOpt =
                roomRepository.findByCreatedByAndIdempotencyKey(actorId, normalizedKey);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }
        ChatRoomDocument existing = existingOpt.get();
        if (existing.getRoomType() != ChatRoomType.GROUP || !Objects.equals(existing.getProjectId(), projectId)) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Idempotency-Key already used for another room");
        }
        ChatRoomMemberDocument self = memberRepository
                .findByRoomIdAndAccountId(existing.getId(), actorId)
                .orElse(null);
        ChatGroupDetailResponse detail = self != null
                ? buildDetailForMember(existing, self, actorId, callerRole)
                : toGroupDetailResponse(existing, 0L, List.of());
        return Optional.of(new GroupCreateResult(detail, false));
    }

    private AuthorizedRoomContext authorizeGroupAccess(
            UUID projectId, UUID groupId, UUID actorId, boolean requireWritable, boolean requireAdmin) {
        if (projectId != null) {
            AuthorizedRoomContext ctx;
            if (requireAdmin) {
                ctx = chatAccessPolicy.requireGroupAdmin(projectId, groupId, actorId, requireWritable);
            } else if (requireWritable) {
                ctx = chatAccessPolicy.requireCanSendMessage(groupId, actorId);
            } else {
                ctx = chatAccessPolicy.requireRoomReadAccess(groupId, actorId);
            }
            requireProjectGroupRoom(ctx.room(), projectId);
            return ctx;
        }
        return authorizeGlobalGroup(groupId, actorId, requireWritable, requireAdmin);
    }

    private AuthorizedRoomContext authorizeGroupLeave(UUID projectId, UUID groupId, UUID actorId) {
        if (projectId != null) {
            AuthorizedRoomContext ctx = chatAccessPolicy.requireCanLeaveGroup(projectId, groupId, actorId);
            requireProjectGroupRoom(ctx.room(), projectId);
            return ctx;
        }
        return authorizeGlobalGroup(groupId, actorId, true, false);
    }

    private AuthorizedRoomContext authorizeGlobalGroup(
            UUID groupId, UUID actorId, boolean requireWritable, boolean requireAdmin) {
        chatAccessPolicy.requireEnabledCaller(actorId);
        ChatRoomDocument room = roomRepository
                .findByIdAndProjectIdIsNullAndRoomType(groupId, ChatRoomType.GROUP)
                .orElseThrow(() -> new ResourceNotFoundException("Global group chat not found"));
        ChatRoomMemberDocument member = memberRepository
                .findByRoomIdAndAccountId(groupId, actorId)
                .filter(m -> m.getStatus() == ChatMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("Global group chat not found"));
        if (requireWritable && room.isArchived()) {
            throw new BusinessConflictException(ErrorCode.GROUP_ARCHIVED, "Group chat is archived");
        }
        if (requireAdmin && member.getRoomRole() != ChatRoomRole.ADMIN) {
            throw new MembershipForbiddenException(
                    ErrorCode.PROJECT_ACCESS_DENIED, "Only Group Admin can perform this action");
        }
        return new AuthorizedRoomContext(room, member, null);
    }

    private AccountSummary validateCandidateAccount(UUID projectId, UUID targetId) {
        if (projectId != null) {
            Set<UUID> validTarget = projectAccessService.findActiveMemberAccountIds(projectId, List.of(targetId));
            if (!validTarget.contains(targetId)) {
                throw new AppException(
                        ErrorCode.ACCOUNT_NOT_ELIGIBLE,
                        "Target account must be an active enabled member of this project");
            }
            return null;
        }
        return accountQueryService
                .findEnabledAccount(targetId)
                .orElseThrow(() -> new AppException(
                        ErrorCode.ACCOUNT_NOT_ELIGIBLE,
                        "Target account must be an active enabled Go account"));
    }

    private ProjectRole requireEnabledCaller(UUID actorId) {
        chatAccessPolicy.requireEnabledCaller(actorId);
        return null;
    }

    private ChatRoomDocument requireProjectGroupRoom(ChatRoomDocument room, UUID expectedProjectId) {
        if (room == null
                || room.getRoomType() != ChatRoomType.GROUP
                || !Objects.equals(room.getProjectId(), expectedProjectId)) {
            throw new ResourceNotFoundException("Group chat not found in project");
        }
        return room;
    }

    private void reactivateDefaultGroupIfEligible(ChatRoomDocument room, Instant now) {
        if (!room.isDefault() || room.getStatus() == ChatRoomStatus.ACTIVE) {
            return;
        }
        long activeCount = memberRepository.countByRoomIdAndStatus(room.getId(), ChatMemberStatus.ACTIVE);
        if (activeCount >= MIN_GROUP_MEMBERS) {
            room.setStatus(ChatRoomStatus.ACTIVE);
            room.setUpdatedAt(now);
            saveRoom(room, "reactivate_default_group");
        }
    }

    private void archiveRoom(ChatRoomDocument room, UUID actorId, Instant now, String operation) {
        room.setStatus(ChatRoomStatus.ARCHIVED);
        room.setArchivedAt(now);
        room.setArchivedBy(actorId);
        room.setUpdatedAt(now);
        saveRoom(room, operation);
        log.info("Archived group chat room={} status=ARCHIVED by actor={}", room.getId(), actorId);
    }

    private void notifyActiveAdminsOfJoinRequest(
            UUID groupId,
            UUID projectId,
            String roomName,
            UUID requestId,
            UUID targetId,
            UUID actorId,
            Instant now) {
        ChatEventPayload joinRequestEvent = new ChatEventPayload(
                ChatEventType.MEMBER_JOIN_REQUESTED,
                groupId,
                projectId,
                now,
                Map.of(
                        "requestId", requestId,
                        "accountId", targetId,
                        "addedBy", actorId,
                        "requestedAt", now));
        List<ChatRoomMemberDocument> activeAdmins = memberRepository
                .findByRoomIdAndStatusOrderByJoinedAtAsc(groupId, ChatMemberStatus.ACTIVE)
                .stream()
                .filter(m -> m.getRoomRole() == ChatRoomRole.ADMIN)
                .toList();
        for (ChatRoomMemberDocument admin : activeAdmins) {
            realtimePublisher.publishToUser(admin.getAccountId(), joinRequestEvent);
        }
        if (applicationEventPublisher != null) {
            Set<UUID> notificationRecipients = activeAdmins.stream()
                    .filter(admin -> !admin.isMuted())
                    .map(ChatRoomMemberDocument::getAccountId)
                    .filter(Objects::nonNull)
                    .filter(id -> !Objects.equals(id, actorId))
                    .collect(Collectors.toSet());
            if (!notificationRecipients.isEmpty()) {
                applicationEventPublisher.publishEvent(new ChatNotificationRequestedEvent(
                        "CHAT_JOIN_REQUESTED",
                        projectId,
                        actorId,
                        "CHAT_ROOM",
                        groupId,
                        groupId,
                        "GROUP",
                        roomName,
                        null,
                        notificationRecipients,
                        Instant.now()));
            }
        }
    }

    private void publishMemberAdded(
            UUID groupId, UUID projectId, UUID accountId, ChatRoomRole role, Instant now) {
        ChatEventPayload payload = new ChatEventPayload(
                ChatEventType.MEMBER_ADDED,
                groupId,
                projectId,
                now,
                Map.of(
                        "accountId", accountId,
                        "roomRole", role != null ? role.name() : ChatRoomRole.MEMBER.name()));
        realtimePublisher.publishToRoom(groupId, projectId, payload);
        realtimePublisher.publishToUser(accountId, payload);
    }

    private void publishMemberRemovedAndRevoke(
            UUID groupId, UUID projectId, UUID accountId, Instant now, String reason) {
        realtimePublisher.publishToRoom(
                groupId,
                projectId,
                new ChatEventPayload(
                        ChatEventType.MEMBER_REMOVED,
                        groupId,
                        projectId,
                        now,
                        Map.of("accountId", accountId)));
        sessionRegistry.revokeRoomAccess(accountId, groupId, projectId, reason);
    }

    private void recordGroupSystemEvent(
            UUID groupId,
            UUID projectId,
            UUID actorAccountId,
            ChatSystemEventType eventType,
            UUID targetAccountId,
            Instant now) {
        ChatMessageService messageService = chatMessageServiceProvider != null
                ? chatMessageServiceProvider.getIfAvailable()
                : null;
        if (messageService == null) {
            return;
        }
        try {
            messageService.recordSystemEvent(groupId, projectId, actorAccountId, eventType, targetAccountId, now);
        } catch (RuntimeException ex) {
            log.warn("Failed to record group system event={} for roomId={}", eventType, groupId, ex);
        }
    }

    private ChatGroupDetailResponse buildDetailForMember(
            ChatRoomDocument room, ChatRoomMemberDocument self, UUID actorId, ProjectRole callerProjectRole) {
        List<ChatRoomMemberDocument> activeMembers =
                memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(room.getId(), ChatMemberStatus.ACTIVE);
        Map<UUID, AccountSummary> summaries = fetchSummaries(
                activeMembers.stream().map(ChatRoomMemberDocument::getAccountId).toList());
        List<ChatRoomMemberResponse> memberResponses = activeMembers.stream()
                .map(m -> toMemberResponse(m, summaries.get(m.getAccountId()), actorId, callerProjectRole))
                .toList();
        return toGroupDetailResponse(room, self.getLastReadSeq(), memberResponses, self.isMuted());
    }

    private Map<UUID, AccountSummary> fetchSummaries(List<UUID> accountIds) {
        if (accountIds == null || accountIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, AccountSummary> result = accountQueryService.findAccountSummariesByIds(accountIds);
        return result != null ? result : Map.of();
    }

    private ChatRoomMemberDocument newActiveMember(
            UUID roomId,
            UUID projectId,
            UUID accountId,
            ChatRoomRole role,
            UUID addedBy,
            UUID approvedBy,
            long lastReadSeq,
            Instant now) {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setId(UUID.randomUUID());
        member.setRoomId(roomId);
        member.setProjectId(projectId);
        member.setAccountId(accountId);
        member.setRoomRole(role);
        member.setStatus(ChatMemberStatus.ACTIVE);
        member.setAddedBy(addedBy);
        member.setApprovedBy(approvedBy);
        member.setLastReadSeq(lastReadSeq);
        member.setVisibleFromSeq(null);
        member.setJoinedAt(now);
        return member;
    }

    private ChatRoomMemberResponse toMemberResponse(
            ChatRoomMemberDocument member, AccountSummary summary, UUID actorId, ProjectRole callerProjectRole) {
        String projectRole = Objects.equals(member.getAccountId(), actorId) && callerProjectRole != null
                ? callerProjectRole.name()
                : null;
        return new ChatRoomMemberResponse(
                member.getId(),
                member.getRoomId(),
                member.getAccountId(),
                summary != null ? summary.displayName() : null,
                summary != null ? summary.avatarUrl() : null,
                member.getRoomRole() != null ? member.getRoomRole().name() : null,
                projectRole,
                member.getStatus() != null ? member.getStatus().name() : null,
                member.getAddedBy(),
                member.getApprovedBy(),
                member.getLastReadSeq(),
                member.getJoinedAt());
    }

    private ChatGroupDetailResponse toGroupDetailResponse(
            ChatRoomDocument room, long lastReadSeq, List<ChatRoomMemberResponse> members) {
        return toGroupDetailResponse(room, lastReadSeq, members, false);
    }

    private ChatGroupDetailResponse toGroupDetailResponse(
            ChatRoomDocument room, long lastReadSeq, List<ChatRoomMemberResponse> members, boolean muted) {
        long unreadCount = Math.max(0L, room.getLastSeq() - lastReadSeq);
        ChatRoomStatus effectiveStatus = room.getStatus() != null ? room.getStatus() : ChatRoomStatus.ACTIVE;
        String resolvedAvatarUrl = resolveAvatarUrl(room);
        return new ChatGroupDetailResponse(
                room.getId(),
                room.getRoomType().name(),
                room.getProjectId(),
                room.isDefault(),
                effectiveStatus,
                room.getName(),
                room.getDescription(),
                room.isRequireApproval(),
                room.getLastSeq(),
                lastReadSeq,
                unreadCount,
                room.getArchivedAt(),
                room.getCreatedBy(),
                room.getCreatedAt(),
                members,
                muted,
                room.getAvatarAttachmentId(),
                resolvedAvatarUrl);
    }

    private void applyAvatarUpdate(
            UUID groupId, UUID actorId, ChatGroupUpdateRequest request, ChatRoomDocument room) {
        ChatAttachmentService attachmentService = chatAttachmentServiceProvider != null
                ? chatAttachmentServiceProvider.getIfAvailable()
                : null;
        if (Boolean.TRUE.equals(request.removeAvatar())) {
            if (attachmentService != null) {
                attachmentService.markDeletedByTarget(ChatAttachmentTargetType.GROUP_AVATAR, groupId);
            }
            room.setAvatarAttachmentId(null);
            room.setAvatarUrl(null);
            return;
        }
        if (request.avatarAttachmentId() != null) {
            if (attachmentService == null) {
                throw new AppException(
                        ErrorCode.VALIDATION_FAILED, "Group avatar storage service is unavailable");
            }
            attachmentService.attachGroupAvatar(groupId, actorId, request.avatarAttachmentId());
            room.setAvatarAttachmentId(request.avatarAttachmentId());
            room.setAvatarUrl(null);
        }
    }

    private void publishGroupUpdated(
            ChatRoomDocument room, String resolvedAvatarUrl, UUID actorId, Instant occurredAt) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("roomId", room.getId());
        data.put("projectId", room.getProjectId());
        data.put("name", room.getName());
        data.put("description", room.getDescription());
        data.put("requireApproval", room.isRequireApproval());
        data.put("avatarAttachmentId", room.getAvatarAttachmentId());
        data.put("avatarUrl", resolvedAvatarUrl);
        data.put("updatedBy", actorId);
        realtimePublisher.publishToRoom(
                room.getId(),
                room.getProjectId(),
                new ChatEventPayload(
                        ChatEventType.GROUP_UPDATED,
                        room.getId(),
                        room.getProjectId(),
                        occurredAt,
                        data));
    }

    private String resolveAvatarUrl(ChatRoomDocument room) {
        if (room == null) {
            return null;
        }
        return resolveAvatarUrls(List.of(room)).get(room.getId());
    }

    private Map<UUID, String> resolveAvatarUrls(Collection<ChatRoomDocument> rooms) {
        if (rooms == null || rooms.isEmpty()) {
            return Map.of();
        }
        ChatAttachmentService attachmentService = chatAttachmentServiceProvider != null
                ? chatAttachmentServiceProvider.getIfAvailable()
                : null;
        List<UUID> attachmentIds = rooms.stream()
                .map(ChatRoomDocument::getAvatarAttachmentId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<UUID, String> attachmentUrls = Map.of();
        if (attachmentService != null && !attachmentIds.isEmpty()) {
            try {
                attachmentUrls = attachmentService.resolveAttachmentDownloadUrls(attachmentIds);
            } catch (RuntimeException ex) {
                log.warn("Failed to resolve group avatar download URLs cleanly: {}", ex.getMessage());
            }
        }
        Map<UUID, String> resolvedByRoom = new LinkedHashMap<>();
        for (ChatRoomDocument room : rooms) {
            if (room == null || room.getId() == null) {
                continue;
            }
            String url = room.getAvatarAttachmentId() != null
                    ? attachmentUrls.get(room.getAvatarAttachmentId())
                    : null;
            if (url == null) {
                url = room.getAvatarUrl();
            }
            if (url != null) {
                resolvedByRoom.put(room.getId(), url);
            }
        }
        return resolvedByRoom;
    }

    private boolean isDefaultGroupProfileEditAllowed() {
        ChatGroupProperties props = chatGroupPropertiesProvider != null
                ? chatGroupPropertiesProvider.getIfAvailable()
                : null;
        return props == null || props.isAllowDefaultGroupProfileEdit();
    }

    private int resolveMaxNameLength() {
        ChatGroupProperties props = chatGroupPropertiesProvider != null
                ? chatGroupPropertiesProvider.getIfAvailable()
                : null;
        return props != null ? props.getMaxNameLength() : DEFAULT_MAX_NAME_LENGTH;
    }

    private int resolveMaxDescriptionLength() {
        ChatGroupProperties props = chatGroupPropertiesProvider != null
                ? chatGroupPropertiesProvider.getIfAvailable()
                : null;
        return props != null ? props.getMaxDescriptionLength() : DEFAULT_MAX_DESCRIPTION_LENGTH;
    }

    private String normalizeOptionalText(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private void saveRoom(ChatRoomDocument room, String operation) {
        try {
            roomRepository.save(room);
            if (applicationEventPublisher != null && room.getId() != null) {
                applicationEventPublisher.publishEvent(new ChatRoomMetadataChangedEvent(room.getId()));
            }
        } catch (DataAccessException ex) {
            chatMetrics.incrementDbWriteError(operation);
            throw ex;
        }
    }

    private void saveMember(ChatRoomMemberDocument member, String operation) {
        try {
            memberRepository.save(member);
        } catch (DataAccessException ex) {
            chatMetrics.incrementDbWriteError(operation);
            throw ex;
        }
    }

    private void saveMembers(List<ChatRoomMemberDocument> members, String operation) {
        try {
            memberRepository.saveAll(members);
        } catch (DataAccessException ex) {
            chatMetrics.incrementDbWriteError(operation);
            throw ex;
        }
    }
}
