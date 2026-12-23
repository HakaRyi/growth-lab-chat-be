package com.go.go.chat.service;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatNotificationRequestedEvent;
import com.go.go.chat.contract.ChatRoomLastActivityResponse;
import com.go.go.chat.contract.ChatRoomMetadataChangedEvent;
import com.go.go.chat.contract.ChatRoomSummaryResponse;
import com.go.go.chat.dto.ChatChannelCreateRequest;
import com.go.go.chat.dto.ChatChannelDetailResponse;
import com.go.go.chat.dto.ChatChannelUpdateRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest;
import com.go.go.chat.dto.ChatJoinRequestDecisionRequest.JoinDecision;
import com.go.go.chat.dto.ChatJoinRequestResponse;
import com.go.go.chat.dto.ChatRoomAddMemberRequest;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChannelAccessPolicy;
import com.go.go.chat.policy.ChannelAccessPolicy.AuthorizedChannelContext;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.chat.websocket.ChatSessionRegistry;
import com.go.go.common.ErrorCode;
import com.go.go.common.authorization.ProjectAccessService;
import com.go.go.common.authorization.ProjectAccessService.ProjectActiveMember;
import com.go.go.common.authorization.ProjectAccessService.ProjectDefaultChannelSeed;
import com.go.go.exception.AppException;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.ResourceNotFoundException;
import com.go.go.project.enums.ProjectRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

/** Implements Project Channel, Default Project Channel, and Global Channel management ({@code F03}, {@code F04}). */
@Slf4j
@Service
public class ChatChannelServiceImpl implements ChatChannelService {

    private static final int MAX_NAME_CODE_POINTS = 120;
    private static final int MAX_DESCRIPTION_CODE_POINTS = 500;
    private static final int MAX_PAGE_SIZE = 50;
    private static final String DEFAULT_CHANNEL_NAME = "General";
    private static final String DEFAULT_CHANNEL_DESCRIPTION = "Default project discussion channel";

    private final ChannelAccessPolicy channelAccessPolicy;
    private final AccountQueryService accountQueryService;
    private final ProjectAccessService projectAccessService;
    private final ChatRoomRepository roomRepository;
    private final ChatRoomMemberRepository memberRepository;
    private final ChatRealtimePublisher realtimePublisher;
    private final ChatSessionRegistry sessionRegistry;
    private final ChatMetrics chatMetrics;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final ObjectProvider<ChatRoomMetadataCacheService> roomMetadataCacheServiceProvider;

    public ChatChannelServiceImpl(
            ChannelAccessPolicy channelAccessPolicy,
            AccountQueryService accountQueryService,
            ProjectAccessService projectAccessService,
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatRealtimePublisher realtimePublisher,
            ChatSessionRegistry sessionRegistry,
            ChatMetrics chatMetrics) {
        this(
                channelAccessPolicy,
                accountQueryService,
                projectAccessService,
                roomRepository,
                memberRepository,
                realtimePublisher,
                sessionRegistry,
                chatMetrics,
                null,
                null);
    }

    public ChatChannelServiceImpl(
            ChannelAccessPolicy channelAccessPolicy,
            AccountQueryService accountQueryService,
            ProjectAccessService projectAccessService,
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatRealtimePublisher realtimePublisher,
            ChatSessionRegistry sessionRegistry,
            ChatMetrics chatMetrics,
            ApplicationEventPublisher applicationEventPublisher) {
        this(
                channelAccessPolicy,
                accountQueryService,
                projectAccessService,
                roomRepository,
                memberRepository,
                realtimePublisher,
                sessionRegistry,
                chatMetrics,
                applicationEventPublisher,
                null);
    }

    @Autowired
    public ChatChannelServiceImpl(
            ChannelAccessPolicy channelAccessPolicy,
            AccountQueryService accountQueryService,
            ProjectAccessService projectAccessService,
            ChatRoomRepository roomRepository,
            ChatRoomMemberRepository memberRepository,
            ChatRealtimePublisher realtimePublisher,
            ChatSessionRegistry sessionRegistry,
            ChatMetrics chatMetrics,
            ApplicationEventPublisher applicationEventPublisher,
            ObjectProvider<ChatRoomMetadataCacheService> roomMetadataCacheServiceProvider) {
        this.channelAccessPolicy = channelAccessPolicy;
        this.accountQueryService = accountQueryService;
        this.projectAccessService = projectAccessService;
        this.roomRepository = roomRepository;
        this.memberRepository = memberRepository;
        this.realtimePublisher = realtimePublisher;
        this.sessionRegistry = sessionRegistry;
        this.chatMetrics = chatMetrics;
        this.applicationEventPublisher = applicationEventPublisher;
        this.roomMetadataCacheServiceProvider = roomMetadataCacheServiceProvider;
    }

    @Override
    public ChannelCreateResult createProjectChannel(
            UUID projectId, UUID callerAccountId, String idempotencyKey, ChatChannelCreateRequest request) {
        channelAccessPolicy.requireProjectOwnerForCreate(projectId, callerAccountId);
        return createChannelInternal(projectId, callerAccountId, idempotencyKey, request);
    }

    @Override
    public ChatRoomPageResponse<ChatRoomSummaryResponse> listProjectChannels(
            UUID projectId, UUID callerAccountId, boolean archived, int page, int size) {
        channelAccessPolicy.requireProjectReadAccess(projectId, callerAccountId);
        validatePagination(page, size);
        ensureDefaultProjectChannelForLegacyProject(projectId, callerAccountId);
        List<ChatRoomMemberDocument> memberships = memberRepository.findByAccountIdAndStatusAndProjectId(
                callerAccountId, ChatMemberStatus.ACTIVE, projectId);
        List<ChatRoomDocument> scopedRooms = archived
                ? roomRepository.findByProjectIdAndRoomTypeAndArchivedAtIsNotNullOrderByUpdatedAtDesc(
                        projectId, ChatRoomType.CHANNEL)
                : roomRepository.findByProjectIdAndRoomTypeAndArchivedAtIsNullOrderByUpdatedAtDesc(
                        projectId, ChatRoomType.CHANNEL);
        return buildPagedSummaries(memberships, scopedRooms, page, size);
    }

    @Override
    public ChatChannelDetailResponse getProjectChannelDetail(UUID projectId, UUID channelId, UUID callerAccountId) {
        AuthorizedChannelContext channelContext =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, false);
        return buildChannelDetail(loadRoomWithCache(channelContext.room()), callerAccountId);
    }

    @Override
    public ChatChannelDetailResponse updateProjectChannelSettings(
            UUID projectId, UUID channelId, UUID callerAccountId, ChatChannelUpdateRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelManager(projectId, channelId, callerAccountId, true, false);
        return updateChannelSettingsInternal(ctx.room(), request, callerAccountId);
    }

    @Override
    public ChatRoomMemberResponse addProjectChannelMember(
            UUID projectId, UUID channelId, UUID callerAccountId, ChatRoomAddMemberRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelMember(projectId, channelId, callerAccountId, true);
        if (ctx.projectRole() == ProjectRole.VIEWER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "VIEWER cannot add channel members");
        }
        boolean bypassApproval =
                ctx.projectRole() == ProjectRole.OWNER || ctx.projectRole() == ProjectRole.ADMIN;
        return addMemberInternal(ctx.room(), callerAccountId, request.accountId(), true, bypassApproval);
    }

    @Override
    public List<ChatJoinRequestResponse> listProjectChannelJoinRequests(
            UUID projectId, UUID channelId, UUID callerAccountId) {
        channelAccessPolicy.requireProjectChannelManager(projectId, channelId, callerAccountId, false, false);
        return listJoinRequestsInternal(channelId);
    }

    @Override
    public ChatRoomMemberResponse handleProjectChannelJoinRequest(
            UUID projectId,
            UUID channelId,
            UUID requestId,
            ChatJoinRequestDecisionRequest decision,
            UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelManager(projectId, channelId, callerAccountId, true, false);
        return handleJoinRequestInternal(ctx.room(), requestId, decision, callerAccountId);
    }

    @Override
    public void removeProjectChannelMember(
            UUID projectId, UUID channelId, UUID callerAccountId, UUID targetAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelOwner(projectId, channelId, callerAccountId, true, false);
        if (callerAccountId.equals(targetAccountId)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Project OWNER cannot remove themselves from a channel");
        }
        ChatRoomMemberDocument target = memberRepository
                .findByRoomIdAndAccountIdAndStatus(channelId, targetAccountId, ChatMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("Channel member was not found"));
        if (ctx.room().isDefault()
                && !projectAccessService.findActiveMemberAccountIds(projectId, List.of(targetAccountId)).isEmpty()) {
            throw new AppException(
                    ErrorCode.VALIDATION_FAILED,
                    "Cannot manually remove an active project member from the default channel");
        }
        removeMemberInternal(ctx.room(), target, callerAccountId, "CHANNEL_MEMBER_REMOVED");
    }

    @Override
    public ChatChannelDetailResponse archiveProjectChannel(UUID projectId, UUID channelId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelOwner(projectId, channelId, callerAccountId, true, true);
        return archiveInternal(ctx.room(), callerAccountId);
    }

    @Override
    public ChatChannelDetailResponse unarchiveProjectChannel(UUID projectId, UUID channelId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireProjectChannelOwner(projectId, channelId, callerAccountId, true, true);
        return unarchiveInternal(ctx.room(), callerAccountId);
    }

    @Override
    public ChannelCreateResult createGlobalChannel(
            UUID callerAccountId, String idempotencyKey, ChatChannelCreateRequest request) {
        channelAccessPolicy.requireEnabledCaller(callerAccountId);
        return createChannelInternal(null, callerAccountId, idempotencyKey, request);
    }

    @Override
    public ChatRoomPageResponse<ChatRoomSummaryResponse> listGlobalChannels(
            UUID callerAccountId, boolean archived, int page, int size) {
        channelAccessPolicy.requireEnabledCaller(callerAccountId);
        validatePagination(page, size);
        List<ChatRoomMemberDocument> memberships =
                memberRepository.findByAccountIdAndStatus(callerAccountId, ChatMemberStatus.ACTIVE).stream()
                        .filter(member -> member.getProjectId() == null)
                        .toList();
        if (memberships.isEmpty()) {
            return new ChatRoomPageResponse<>(List.of(), page, size, 0L, 0, page == 0, true);
        }
        List<UUID> joinedRoomIds = memberships.stream()
                .map(ChatRoomMemberDocument::getRoomId)
                .toList();
        List<ChatRoomDocument> scopedRooms = archived
                ? roomRepository.findByIdInAndProjectIdIsNullAndRoomTypeAndArchivedAtIsNotNullOrderByUpdatedAtDesc(
                        joinedRoomIds, ChatRoomType.CHANNEL)
                : roomRepository.findByIdInAndProjectIdIsNullAndRoomTypeAndArchivedAtIsNullOrderByUpdatedAtDesc(
                        joinedRoomIds, ChatRoomType.CHANNEL);
        return buildPagedSummaries(memberships, scopedRooms, page, size);
    }

    @Override
    public ChatChannelDetailResponse getGlobalChannelDetail(UUID channelId, UUID callerAccountId) {
        AuthorizedChannelContext channelContext =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, false);
        return buildChannelDetail(loadRoomWithCache(channelContext.room()), callerAccountId);
    }

    private ChatRoomDocument loadRoomWithCache(ChatRoomDocument authoritativeRoom) {
        ChatRoomMetadataCacheService cacheService = roomMetadataCacheServiceProvider != null
                ? roomMetadataCacheServiceProvider.getIfAvailable()
                : null;
        return cacheService != null ? cacheService.loadWithCachedDisplayMetadata(authoritativeRoom) : authoritativeRoom;
    }

    @Override
    public ChatChannelDetailResponse updateGlobalChannelSettings(
            UUID channelId, UUID callerAccountId, ChatChannelUpdateRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelAdmin(channelId, callerAccountId, true, false);
        return updateChannelSettingsInternal(ctx.room(), request, callerAccountId);
    }

    @Override
    public ChatRoomMemberResponse addGlobalChannelMember(
            UUID channelId, UUID callerAccountId, ChatRoomAddMemberRequest request) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelMember(channelId, callerAccountId, true);
        boolean bypassApproval = ctx.member().getRoomRole() == ChatRoomRole.ADMIN;
        return addMemberInternal(ctx.room(), callerAccountId, request.accountId(), false, bypassApproval);
    }

    @Override
    public List<ChatJoinRequestResponse> listGlobalChannelJoinRequests(UUID channelId, UUID callerAccountId) {
        channelAccessPolicy.requireGlobalChannelAdmin(channelId, callerAccountId, false, false);
        return listJoinRequestsInternal(channelId);
    }

    @Override
    public ChatRoomMemberResponse handleGlobalChannelJoinRequest(
            UUID channelId, UUID requestId, ChatJoinRequestDecisionRequest decision, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelAdmin(channelId, callerAccountId, true, false);
        return handleJoinRequestInternal(ctx.room(), requestId, decision, callerAccountId);
    }

    @Override
    public void removeGlobalChannelMember(UUID channelId, UUID callerAccountId, UUID targetAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelAdmin(channelId, callerAccountId, true, false);
        ChatRoomMemberDocument target = memberRepository
                .findByRoomIdAndAccountIdAndStatus(channelId, targetAccountId, ChatMemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("Channel member was not found"));
        if (target.getRoomRole() == ChatRoomRole.ADMIN
                && memberRepository.countByRoomIdAndStatusAndRoomRole(
                                channelId, ChatMemberStatus.ACTIVE, ChatRoomRole.ADMIN)
                        <= 1) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Cannot remove the last ADMIN of a global channel");
        }
        removeMemberInternal(ctx.room(), target, callerAccountId, "CHANNEL_MEMBER_REMOVED");
    }

    @Override
    public ChatChannelDetailResponse archiveGlobalChannel(UUID channelId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelAdmin(channelId, callerAccountId, true, true);
        return archiveInternal(ctx.room(), callerAccountId);
    }

    @Override
    public ChatChannelDetailResponse unarchiveGlobalChannel(UUID channelId, UUID callerAccountId) {
        AuthorizedChannelContext ctx =
                channelAccessPolicy.requireGlobalChannelAdmin(channelId, callerAccountId, true, true);
        return unarchiveInternal(ctx.room(), callerAccountId);
    }

    @Override
    public void ensureDefaultProjectChannel(UUID projectId, UUID ownerAccountId) {
        if (projectId == null || ownerAccountId == null) {
            return;
        }
        ChatRoomDocument defaultChannel = roomRepository
                .findByProjectIdAndRoomTypeAndIsDefaultTrue(projectId, ChatRoomType.CHANNEL)
                .orElseGet(() -> createDefaultChannelDocument(projectId, ownerAccountId, null));
        ensureDefaultChannelMember(defaultChannel, ownerAccountId, ownerAccountId, ChatRoomRole.ADMIN, false);
    }

    @Override
    public void syncMemberToDefaultProjectChannel(UUID projectId, UUID accountId, UUID addedBy) {
        if (projectId == null || accountId == null) {
            return;
        }
        Optional<ChatRoomDocument> defaultChannel =
                roomRepository.findByProjectIdAndRoomTypeAndIsDefaultTrue(projectId, ChatRoomType.CHANNEL);
        if (defaultChannel.isEmpty()) {
            ensureDefaultProjectChannelForLegacyProject(projectId, null);
            defaultChannel =
                    roomRepository.findByProjectIdAndRoomTypeAndIsDefaultTrue(projectId, ChatRoomType.CHANNEL);
        }
        if (defaultChannel.isEmpty()) {
            log.warn("Default channel missing for project {}, skipping member sync", projectId);
            return;
        }
        UUID actor = addedBy != null ? addedBy : accountId;
        ensureDefaultChannelMember(defaultChannel.get(), accountId, actor, ChatRoomRole.MEMBER, true);
    }

    @Override
    public int backfillMissingDefaultProjectChannels() {
        Set<UUID> existingProjectIds = roomRepository.findByRoomTypeAndIsDefaultTrue(ChatRoomType.CHANNEL).stream()
                .map(ChatRoomDocument::getProjectId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        List<ProjectDefaultChannelSeed> seeds = projectAccessService.findAllProjectDefaultChannelSeeds();
        int createdCount = 0;
        for (ProjectDefaultChannelSeed seed : seeds) {
            if (existingProjectIds.contains(seed.projectId()) || seed.activeMembers().isEmpty()) {
                continue;
            }
            try {
                if (provisionDefaultProjectChannelFromSeed(seed)) {
                    createdCount++;
                }
            } catch (RuntimeException ex) {
                log.warn("Failed to backfill default channel for legacy project {}", seed.projectId(), ex);
            }
        }
        if (createdCount > 0) {
            log.info("Backfilled default project channel for {} legacy project(s)", createdCount);
        }
        return createdCount;
    }

    private void ensureDefaultProjectChannelForLegacyProject(UUID projectId, UUID callerAccountId) {
        if (projectId == null) {
            return;
        }
        Optional<ChatRoomDocument> existingOpt =
                roomRepository.findByProjectIdAndRoomTypeAndIsDefaultTrue(projectId, ChatRoomType.CHANNEL);
        if (existingOpt.isEmpty()) {
            projectAccessService
                    .findProjectDefaultChannelSeed(projectId)
                    .filter(seed -> !seed.activeMembers().isEmpty())
                    .ifPresent(seed -> {
                        try {
                            provisionDefaultProjectChannelFromSeed(seed);
                        } catch (RuntimeException ex) {
                            log.warn("Failed to lazily provision default channel for project {}", projectId, ex);
                        }
                    });
            return;
        }
        if (callerAccountId != null
                && memberRepository.findByRoomIdAndAccountId(existingOpt.get().getId(), callerAccountId).isEmpty()) {
            ProjectRole role = projectAccessService
                    .findActiveMemberRoles(projectId, List.of(callerAccountId))
                    .get(callerAccountId);
            if (role != null) {
                ChatRoomRole roomRole = role == ProjectRole.OWNER ? ChatRoomRole.ADMIN : ChatRoomRole.MEMBER;
                ensureDefaultChannelMember(existingOpt.get(), callerAccountId, callerAccountId, roomRole, false);
            }
        }
    }

    private boolean provisionDefaultProjectChannelFromSeed(ProjectDefaultChannelSeed seed) {
        boolean alreadyExists = roomRepository
                .findByProjectIdAndRoomTypeAndIsDefaultTrue(seed.projectId(), ChatRoomType.CHANNEL)
                .isPresent();
        if (alreadyExists || seed.activeMembers().isEmpty()) {
            return false;
        }
        UUID ownerAccountId = seed.activeMembers().stream()
                .filter(member -> member.role() == ProjectRole.OWNER)
                .map(ProjectActiveMember::accountId)
                .findFirst()
                .orElse(seed.activeMembers().getFirst().accountId());

        ChatRoomDocument defaultChannel =
                createDefaultChannelDocument(seed.projectId(), ownerAccountId, seed.archivedAt());
        for (ProjectActiveMember member : seed.activeMembers()) {
            ChatRoomRole roomRole = member.role() == ProjectRole.OWNER ? ChatRoomRole.ADMIN : ChatRoomRole.MEMBER;
            ensureDefaultChannelMember(defaultChannel, member.accountId(), ownerAccountId, roomRole, false);
        }
        return true;
    }

    @Override
    public void revokeMemberFromProjectChannels(UUID projectId, UUID accountId, UUID revokedBy) {
        if (projectId == null || accountId == null) {
            return;
        }
        List<ChatRoomMemberDocument> memberships = memberRepository.findByAccountIdAndStatusInAndProjectId(
                accountId, List.of(ChatMemberStatus.ACTIVE, ChatMemberStatus.PENDING_APPROVAL), projectId);
        if (memberships.isEmpty()) {
            return;
        }
        Set<UUID> roomIds = new LinkedHashSet<>();
        for (ChatRoomMemberDocument membership : memberships) {
            roomIds.add(membership.getRoomId());
        }
        Map<UUID, ChatRoomDocument> roomsById = new LinkedHashMap<>();
        for (ChatRoomDocument room : roomRepository.findAllById(roomIds)) {
            roomsById.put(room.getId(), room);
        }
        UUID actor = revokedBy != null ? revokedBy : accountId;
        for (ChatRoomMemberDocument membership : memberships) {
            ChatRoomDocument room = roomsById.get(membership.getRoomId());
            if (room != null && room.getRoomType() == ChatRoomType.CHANNEL) {
                removeMemberInternal(room, membership, actor, "PROJECT_MEMBERSHIP_REVOKED");
            }
        }
    }

    private ChannelCreateResult createChannelInternal(
            UUID projectId, UUID callerAccountId, String rawIdempotencyKey, ChatChannelCreateRequest request) {
        String normalizedKey = normalizeIdempotencyKey(rawIdempotencyKey);
        if (normalizedKey != null) {
            Optional<ChatRoomDocument> existing =
                    roomRepository.findByCreatedByAndIdempotencyKey(callerAccountId, normalizedKey);
            if (existing.isPresent()) {
                return resolveIdempotentCreate(existing.get(), projectId, callerAccountId);
            }
        }

        String name = normalizeAndValidateName(request.name());
        String nameKey = projectId != null ? ChatRoomDocument.normalizeNameKey(name) : null;
        String description = normalizeAndValidateDescription(request.description());

        if (projectId != null
                && roomRepository.findByProjectIdAndRoomTypeAndNameKey(projectId, ChatRoomType.CHANNEL, nameKey)
                        .isPresent()) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Channel name already exists in this project");
        }

        Set<UUID> targetMemberIds = validateRequestedMembers(
                projectId, callerAccountId, request.memberAccountIds());

        Instant now = Instant.now();
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(UUID.randomUUID());
        room.setRoomType(ChatRoomType.CHANNEL);
        room.setProjectId(projectId);
        room.setDefault(false);
        room.setStatus(ChatRoomStatus.ACTIVE);
        room.setName(name);
        room.setNameKey(nameKey);
        room.setDescription(description);
        room.setRequireApproval(Boolean.TRUE.equals(request.requireApproval()));
        room.setLastSeq(0L);
        room.setIdempotencyKey(normalizedKey);
        room.setCreatedBy(callerAccountId);
        room.setCreatedAt(now);
        room.setUpdatedAt(now);

        ChatRoomDocument savedRoom;
        try {
            savedRoom = roomRepository.save(room);
        } catch (DuplicateKeyException ex) {
            if (normalizedKey != null) {
                Optional<ChatRoomDocument> retryMatch =
                        roomRepository.findByCreatedByAndIdempotencyKey(callerAccountId, normalizedKey);
                if (retryMatch.isPresent()) {
                    return resolveIdempotentCreate(retryMatch.get(), projectId, callerAccountId);
                }
            }
            if (projectId != null
                    && roomRepository.findByProjectIdAndRoomTypeAndNameKey(projectId, ChatRoomType.CHANNEL, nameKey)
                            .isPresent()) {
                throw new BusinessConflictException(
                        ErrorCode.RESOURCE_CONFLICT, "Channel name already exists in this project");
            }
            throw ex;
        }

        List<ChatRoomMemberDocument> membersToSave = buildInitialChannelMembers(
                savedRoom, callerAccountId, targetMemberIds, now);
        List<ChatRoomMemberDocument> savedMembers = memberRepository.saveAll(membersToSave);

        Map<UUID, AccountSummary> summaries = fetchAccountSummaries(savedMembers);
        for (ChatRoomMemberDocument member : savedMembers) {
            publishMemberAddedEvent(savedRoom, member, summaries.get(member.getAccountId()));
        }

        return new ChannelCreateResult(buildChannelDetail(savedRoom, callerAccountId), true);
    }

    private ChannelCreateResult resolveIdempotentCreate(
            ChatRoomDocument existing, UUID expectedProjectId, UUID callerAccountId) {
        if (existing.getRoomType() != ChatRoomType.CHANNEL
                || !Objects.equals(existing.getProjectId(), expectedProjectId)) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Idempotency-Key was already used for another room");
        }
        return new ChannelCreateResult(buildChannelDetail(existing, callerAccountId), false);
    }

    private Set<UUID> validateRequestedMembers(
            UUID projectId, UUID callerAccountId, List<UUID> rawMemberIds) {
        Set<UUID> requestedIds = new LinkedHashSet<>();
        if (rawMemberIds != null) {
            for (UUID id : rawMemberIds) {
                if (id != null && !id.equals(callerAccountId)) {
                    requestedIds.add(id);
                }
            }
        }
        if (requestedIds.isEmpty()) {
            return requestedIds;
        }

        if (projectId != null) {
            Set<UUID> activeProjectIds = projectAccessService.findActiveMemberAccountIds(projectId, requestedIds);
            if (activeProjectIds.size() != requestedIds.size()) {
                throw new ResourceNotFoundException(
                        "One or more member accounts are not active members of this project");
            }
        } else {
            Map<UUID, AccountSummary> summaries = accountQueryService.findAccountSummariesByIds(requestedIds);
            for (UUID id : requestedIds) {
                AccountSummary summary = summaries.get(id);
                if (summary == null || !summary.enabled()) {
                    throw new ResourceNotFoundException("One or more member accounts were not found or disabled");
                }
            }
        }
        return requestedIds;
    }

    private List<ChatRoomMemberDocument> buildInitialChannelMembers(
            ChatRoomDocument room, UUID callerAccountId, Set<UUID> additionalMemberIds, Instant now) {
        List<ChatRoomMemberDocument> members = new ArrayList<>(1 + additionalMemberIds.size());
        members.add(newActiveMember(room, callerAccountId, callerAccountId, ChatRoomRole.ADMIN, now));
        for (UUID memberAccountId : additionalMemberIds) {
            members.add(newActiveMember(room, memberAccountId, callerAccountId, ChatRoomRole.MEMBER, now));
        }
        return members;
    }

    private ChatChannelDetailResponse updateChannelSettingsInternal(
            ChatRoomDocument room, ChatChannelUpdateRequest request, UUID callerAccountId) {
        if (room.isDefault()) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Default project channel does not support approval settings");
        }
        if (request != null
                && request.requireApproval() != null
                && request.requireApproval() != room.isRequireApproval()) {
            room.setRequireApproval(request.requireApproval());
            room.setUpdatedAt(Instant.now());
            room = roomRepository.save(room);
            publishRoomMetadataChanged(room.getId());
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("requireApproval", room.isRequireApproval());
            publishRoomEventSafe(room, ChatEventType.CHANNEL_UPDATED, data);
        }
        return buildChannelDetail(room, callerAccountId);
    }

    private ChatRoomMemberResponse addMemberInternal(
            ChatRoomDocument room,
            UUID callerAccountId,
            UUID targetAccountId,
            boolean projectScoped,
            boolean bypassApproval) {
        if (projectScoped) {
            if (projectAccessService.findActiveMemberAccountIds(room.getProjectId(), List.of(targetAccountId)).isEmpty()) {
                throw new ResourceNotFoundException("Target account is not an active member of this project");
            }
        } else {
            if (accountQueryService.findEnabledAccount(targetAccountId).isEmpty()) {
                throw new ResourceNotFoundException("Target account was not found or disabled");
            }
        }

        boolean needsApproval = !room.isDefault() && room.isRequireApproval() && !bypassApproval;
        Instant now = Instant.now();
        Optional<ChatRoomMemberDocument> existingOpt =
                memberRepository.findByRoomIdAndAccountId(room.getId(), targetAccountId);
        ChatRoomMemberDocument member;
        if (existingOpt.isPresent()) {
            ChatRoomMemberDocument existing = existingOpt.get();
            if (existing.getStatus() == ChatMemberStatus.ACTIVE) {
                throw new BusinessConflictException(
                        ErrorCode.RESOURCE_CONFLICT, "Account is already an active member of this channel");
            }
            if (existing.getStatus() == ChatMemberStatus.PENDING_APPROVAL && needsApproval) {
                throw new BusinessConflictException(
                        ErrorCode.RESOURCE_CONFLICT, "A join request is already pending approval for this account");
            }
            boolean promotedFromPending = existing.getStatus() == ChatMemberStatus.PENDING_APPROVAL;
            existing.setStatus(needsApproval ? ChatMemberStatus.PENDING_APPROVAL : ChatMemberStatus.ACTIVE);
            existing.setRoomRole(ChatRoomRole.MEMBER);
            existing.setAddedBy(promotedFromPending ? existing.getAddedBy() : callerAccountId);
            existing.setApprovedBy(promotedFromPending && !needsApproval ? callerAccountId : null);
            existing.setLastReadSeq(Math.max(existing.getLastReadSeq(), Math.max(0L, room.getLastSeq())));
            existing.setVisibleFromSeq(null);
            existing.setJoinedAt(now);
            existing.setRemovedAt(null);
            existing.setRemovedBy(null);
            member = memberRepository.save(existing);
        } else {
            ChatRoomMemberDocument fresh =
                    newActiveMember(room, targetAccountId, callerAccountId, ChatRoomRole.MEMBER, now);
            if (needsApproval) {
                fresh.setStatus(ChatMemberStatus.PENDING_APPROVAL);
            }
            member = memberRepository.save(fresh);
        }

        AccountSummary summary = accountQueryService.findEnabledAccount(targetAccountId).orElse(null);
        if (member.getStatus() == ChatMemberStatus.PENDING_APPROVAL) {
            publishMemberJoinRequestedEvent(room, member, summary);
        } else {
            publishMemberAddedEvent(room, member, summary);
        }

        ProjectRole projectRole = room.getProjectId() != null
                ? projectAccessService.findActiveMemberRoles(room.getProjectId(), List.of(targetAccountId))
                        .get(targetAccountId)
                : null;
        return toMemberResponse(member, summary, projectRole);
    }

    private List<ChatJoinRequestResponse> listJoinRequestsInternal(UUID channelId) {
        List<ChatRoomMemberDocument> pending =
                memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(channelId, ChatMemberStatus.PENDING_APPROVAL);
        if (pending.isEmpty()) {
            return List.of();
        }
        Map<UUID, AccountSummary> summaries = fetchAccountSummaries(pending);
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

    private ChatRoomMemberResponse handleJoinRequestInternal(
            ChatRoomDocument room,
            UUID requestId,
            ChatJoinRequestDecisionRequest decision,
            UUID callerAccountId) {
        ChatRoomMemberDocument member = memberRepository
                .findById(requestId)
                .filter(m -> Objects.equals(m.getRoomId(), room.getId())
                        && m.getStatus() == ChatMemberStatus.PENDING_APPROVAL)
                .orElseThrow(() -> new ResourceNotFoundException("Pending join request not found"));

        Instant now = Instant.now();
        if (decision.decision() == JoinDecision.APPROVE) {
            member.setStatus(ChatMemberStatus.ACTIVE);
            member.setApprovedBy(callerAccountId);
            member.setLastReadSeq(Math.max(member.getLastReadSeq(), Math.max(0L, room.getLastSeq())));
            member.setVisibleFromSeq(null);
            member.setJoinedAt(now);
            member = memberRepository.save(member);
            AccountSummary summary = accountQueryService.findEnabledAccount(member.getAccountId()).orElse(null);
            publishMemberAddedEvent(room, member, summary);
            ProjectRole projectRole = room.getProjectId() != null
                    ? projectAccessService.findActiveMemberRoles(room.getProjectId(), List.of(member.getAccountId()))
                            .get(member.getAccountId())
                    : null;
            return toMemberResponse(member, summary, projectRole);
        }

        member.setStatus(ChatMemberStatus.REMOVED);
        member.setRemovedAt(now);
        member.setRemovedBy(callerAccountId);
        member = memberRepository.save(member);
        AccountSummary summary = accountQueryService.findEnabledAccount(member.getAccountId()).orElse(null);
        ProjectRole projectRole = room.getProjectId() != null
                ? projectAccessService.findActiveMemberRoles(room.getProjectId(), List.of(member.getAccountId()))
                        .get(member.getAccountId())
                : null;
        return toMemberResponse(member, summary, projectRole);
    }

    private void publishMemberJoinRequestedEvent(
            ChatRoomDocument room, ChatRoomMemberDocument member, AccountSummary summary) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("requestId", member.getId());
        data.put("accountId", member.getAccountId());
        data.put("displayName", summary != null ? summary.displayName() : null);
        data.put("avatarUrl", summary != null ? summary.avatarUrl() : null);
        data.put("requestedBy", member.getAddedBy());
        data.put("requestedAt", member.getJoinedAt());
        publishRoomEventSafe(room, ChatEventType.MEMBER_JOIN_REQUESTED, data);

        if (applicationEventPublisher == null) {
            return;
        }
        UUID actorId = member.getAddedBy() != null ? member.getAddedBy() : member.getAccountId();
        List<ChatRoomMemberDocument> activeMembers =
                memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(room.getId(), ChatMemberStatus.ACTIVE);
        if (activeMembers.isEmpty()) {
            return;
        }
        Set<UUID> recipients;
        if (room.getProjectId() != null) {
            Map<UUID, ProjectRole> projectRoles = projectAccessService.findActiveMemberRoles(
                    room.getProjectId(),
                    activeMembers.stream().map(ChatRoomMemberDocument::getAccountId).toList());
            recipients = activeMembers.stream()
                    .filter(m -> !m.isMuted())
                    .map(ChatRoomMemberDocument::getAccountId)
                    .filter(Objects::nonNull)
                    .filter(id -> !Objects.equals(id, actorId))
                    .filter(id -> {
                        ProjectRole role = projectRoles.get(id);
                        return role == ProjectRole.OWNER || role == ProjectRole.ADMIN;
                    })
                    .collect(Collectors.toSet());
        } else {
            recipients = activeMembers.stream()
                    .filter(m -> !m.isMuted() && m.getRoomRole() == ChatRoomRole.ADMIN)
                    .map(ChatRoomMemberDocument::getAccountId)
                    .filter(Objects::nonNull)
                    .filter(id -> !Objects.equals(id, actorId))
                    .collect(Collectors.toSet());
        }
        if (!recipients.isEmpty()) {
            applicationEventPublisher.publishEvent(new ChatNotificationRequestedEvent(
                    "CHAT_JOIN_REQUESTED",
                    room.getProjectId(),
                    actorId,
                    "CHAT_ROOM",
                    room.getId(),
                    room.getId(),
                    "CHANNEL",
                    room.getName(),
                    null,
                    recipients,
                    Instant.now()));
        }
    }

    private void removeMemberInternal(
            ChatRoomDocument room, ChatRoomMemberDocument target, UUID callerAccountId, String reason) {
        target.setStatus(ChatMemberStatus.REMOVED);
        target.setRemovedAt(Instant.now());
        target.setRemovedBy(callerAccountId);
        memberRepository.save(target);

        Map<String, Object> removedData = new LinkedHashMap<>();
        removedData.put("accountId", target.getAccountId());
        removedData.put("removedBy", callerAccountId);
        removedData.put("reason", reason);
        publishRoomEventSafe(room, ChatEventType.MEMBER_REMOVED, removedData);

        try {
            sessionRegistry.revokeRoomAccess(
                    target.getAccountId(), room.getId(), room.getProjectId(), reason);
        } catch (RuntimeException ex) {
            log.warn("Failed to revoke WebSocket session for removed member in room {}", room.getId(), ex);
            chatMetrics.incrementWsBroadcastError(ChatEventType.ACCESS_REVOKED.name());
        }
    }

    private ChatChannelDetailResponse archiveInternal(ChatRoomDocument room, UUID callerAccountId) {
        if (room.isDefault()) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Default project channel cannot be archived independently");
        }
        if (room.isArchived()) {
            return buildChannelDetail(room, callerAccountId);
        }
        Instant now = Instant.now();
        room.setArchivedAt(now);
        room.setArchivedBy(callerAccountId);
        room.setStatus(ChatRoomStatus.ARCHIVED);
        room.setUpdatedAt(now);
        ChatRoomDocument saved = roomRepository.save(room);
        publishRoomMetadataChanged(saved.getId());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("archivedBy", callerAccountId);
        data.put("archivedAt", now);
        publishRoomEventSafe(saved, ChatEventType.CHANNEL_ARCHIVED, data);
        return buildChannelDetail(saved, callerAccountId);
    }

    private ChatChannelDetailResponse unarchiveInternal(ChatRoomDocument room, UUID callerAccountId) {
        if (!room.isArchived()) {
            return buildChannelDetail(room, callerAccountId);
        }
        Instant now = Instant.now();
        room.setArchivedAt(null);
        room.setArchivedBy(null);
        room.setStatus(ChatRoomStatus.ACTIVE);
        room.setUpdatedAt(now);
        ChatRoomDocument saved = roomRepository.save(room);
        publishRoomMetadataChanged(saved.getId());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("unarchivedBy", callerAccountId);
        data.put("unarchivedAt", now);
        publishRoomEventSafe(saved, ChatEventType.CHANNEL_UNARCHIVED, data);
        return buildChannelDetail(saved, callerAccountId);
    }

    private ChatRoomDocument createDefaultChannelDocument(
            UUID projectId, UUID ownerAccountId, Instant projectArchivedAt) {
        Instant now = Instant.now();
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(UUID.randomUUID());
        room.setRoomType(ChatRoomType.CHANNEL);
        room.setProjectId(projectId);
        room.setDefault(true);
        room.setStatus(projectArchivedAt != null ? ChatRoomStatus.ARCHIVED : ChatRoomStatus.ACTIVE);
        room.setArchivedAt(projectArchivedAt);
        room.setArchivedBy(projectArchivedAt != null ? ownerAccountId : null);
        room.setName(DEFAULT_CHANNEL_NAME);
        room.setNameKey(ChatRoomDocument.normalizeNameKey(DEFAULT_CHANNEL_NAME));
        room.setDescription(DEFAULT_CHANNEL_DESCRIPTION);
        room.setRequireApproval(false);
        room.setLastSeq(0L);
        room.setCreatedBy(ownerAccountId);
        room.setCreatedAt(now);
        room.setUpdatedAt(now);
        try {
            return roomRepository.save(room);
        } catch (DuplicateKeyException ex) {
            return roomRepository
                    .findByProjectIdAndRoomTypeAndIsDefaultTrue(projectId, ChatRoomType.CHANNEL)
                    .orElseThrow(() -> ex);
        }
    }

    private void ensureDefaultChannelMember(
            ChatRoomDocument room, UUID accountId, UUID addedBy, ChatRoomRole role, boolean publishWs) {
        Optional<ChatRoomMemberDocument> existingOpt =
                memberRepository.findByRoomIdAndAccountId(room.getId(), accountId);
        if (existingOpt.isPresent()) {
            ChatRoomMemberDocument existing = existingOpt.get();
            if (existing.getStatus() == ChatMemberStatus.ACTIVE) {
                return;
            }
            existing.setStatus(ChatMemberStatus.ACTIVE);
            existing.setRoomRole(role);
            existing.setAddedBy(addedBy);
            existing.setLastReadSeq(Math.max(existing.getLastReadSeq(), Math.max(0L, room.getLastSeq())));
            existing.setJoinedAt(Instant.now());
            existing.setRemovedAt(null);
            existing.setRemovedBy(null);
            ChatRoomMemberDocument saved = memberRepository.save(existing);
            if (publishWs) {
                AccountSummary summary = accountQueryService.findEnabledAccount(accountId).orElse(null);
                publishMemberAddedEvent(room, saved, summary);
            }
            return;
        }

        ChatRoomMemberDocument member = newActiveMember(room, accountId, addedBy, role, Instant.now());
        try {
            ChatRoomMemberDocument saved = memberRepository.save(member);
            if (publishWs) {
                AccountSummary summary = accountQueryService.findEnabledAccount(accountId).orElse(null);
                publishMemberAddedEvent(room, saved, summary);
            }
        } catch (DuplicateKeyException ex) {
            log.debug("Default channel member {} already exists in room {}", accountId, room.getId());
        }
    }

    private ChatRoomPageResponse<ChatRoomSummaryResponse> buildPagedSummaries(
            List<ChatRoomMemberDocument> memberships, List<ChatRoomDocument> scopedRooms, int page, int size) {
        Map<UUID, ChatRoomMemberDocument> membershipByRoomId = new LinkedHashMap<>();
        for (ChatRoomMemberDocument membership : memberships) {
            membershipByRoomId.put(membership.getRoomId(), membership);
        }

        List<ChatRoomDocument> joinedRooms = scopedRooms.stream()
                .filter(room -> membershipByRoomId.containsKey(room.getId()))
                .toList();

        long totalElements = joinedRooms.size();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / size);
        int fromIndex = Math.min(page * size, joinedRooms.size());
        int toIndex = Math.min(fromIndex + size, joinedRooms.size());

        List<ChatRoomDocument> pageRooms = joinedRooms.subList(fromIndex, toIndex);
        Set<UUID> lastActivitySenderIds = ChatLastActivityService.collectLastActivitySenderIds(pageRooms);
        Map<UUID, AccountSummary> senderSummaries = lastActivitySenderIds.isEmpty()
                ? Map.of()
                : accountQueryService.findAccountSummariesByIds(lastActivitySenderIds);

        List<ChatRoomSummaryResponse> items = new ArrayList<>(pageRooms.size());
        for (ChatRoomDocument room : pageRooms) {
            ChatRoomMemberDocument member = membershipByRoomId.get(room.getId());
            items.add(new ChatRoomSummaryResponse(
                    room.getId(),
                    room.getRoomType().name(),
                    room.getProjectId(),
                    room.isDefault(),
                    room.getName(),
                    room.getLastSeq(),
                    member.getLastReadSeq(),
                    member.computeUnreadCount(room.getLastSeq()),
                    room.isArchived(),
                    room.getUpdatedAt(),
                    ChatLastActivityService.toLastActivityResponse(room.getLastActivity(), senderSummaries),
                    member.isMuted()));
        }

        boolean first = page == 0;
        boolean last = totalPages == 0 || page >= totalPages - 1;
        return new ChatRoomPageResponse<>(items, page, size, totalElements, totalPages, first, last);
    }

    private ChatChannelDetailResponse buildChannelDetail(ChatRoomDocument room, UUID callerAccountId) {
        List<ChatRoomMemberDocument> activeMembers =
                memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(room.getId(), ChatMemberStatus.ACTIVE);
        Map<UUID, AccountSummary> summaries = fetchAccountSummaries(activeMembers);
        Map<UUID, ProjectRole> projectRoles = room.getProjectId() != null
                ? projectAccessService.findActiveMemberRoles(
                        room.getProjectId(),
                        activeMembers.stream().map(ChatRoomMemberDocument::getAccountId).toList())
                : Map.of();

        boolean callerMuted = activeMembers.stream()
                .anyMatch(member -> Objects.equals(member.getAccountId(), callerAccountId) && member.isMuted());

        List<ChatRoomMemberResponse> memberResponses = activeMembers.stream()
                .map(member -> toMemberResponse(
                        member,
                        summaries.get(member.getAccountId()),
                        projectRoles.get(member.getAccountId())))
                .toList();

        return new ChatChannelDetailResponse(
                room.getId(),
                room.getRoomType().name(),
                room.getProjectId(),
                room.isDefault(),
                room.getName(),
                room.getDescription(),
                room.isRequireApproval(),
                room.getArchivedAt(),
                room.getArchivedBy(),
                room.getCreatedBy(),
                room.getCreatedAt(),
                memberResponses,
                callerMuted);
    }

    private Map<UUID, AccountSummary> fetchAccountSummaries(List<ChatRoomMemberDocument> members) {
        Set<UUID> accountIds = new LinkedHashSet<>();
        for (ChatRoomMemberDocument member : members) {
            if (member.getAccountId() != null) {
                accountIds.add(member.getAccountId());
            }
        }
        return accountIds.isEmpty() ? Map.of() : accountQueryService.findAccountSummariesByIds(accountIds);
    }

    private ChatRoomMemberResponse toMemberResponse(
            ChatRoomMemberDocument member, AccountSummary summary, ProjectRole projectRole) {
        return new ChatRoomMemberResponse(
                member.getId(),
                member.getRoomId(),
                member.getAccountId(),
                summary != null ? summary.displayName() : null,
                summary != null ? summary.avatarUrl() : null,
                member.getRoomRole() != null ? member.getRoomRole().name() : null,
                projectRole != null ? projectRole.name() : null,
                member.getStatus() != null ? member.getStatus().name() : null,
                member.getAddedBy(),
                member.getApprovedBy(),
                member.getLastReadSeq(),
                member.getJoinedAt());
    }

    private void publishMemberAddedEvent(
            ChatRoomDocument room, ChatRoomMemberDocument member, AccountSummary summary) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("accountId", member.getAccountId());
        data.put("displayName", summary != null ? summary.displayName() : null);
        data.put("avatarUrl", summary != null ? summary.avatarUrl() : null);
        data.put("roomRole", member.getRoomRole().name());
        data.put("status", member.getStatus().name());
        data.put("addedBy", member.getAddedBy());
        data.put("joinedAt", member.getJoinedAt());
        publishRoomEventSafe(room, ChatEventType.MEMBER_ADDED, data);
    }

    private void publishRoomEventSafe(ChatRoomDocument room, ChatEventType eventType, Object data) {
        try {
            realtimePublisher.publishToRoom(
                    room.getId(),
                    room.getProjectId(),
                    new ChatEventPayload(eventType, room.getId(), room.getProjectId(), Instant.now(), data));
        } catch (RuntimeException ex) {
            log.warn("Failed to publish {} WebSocket event for room {}", eventType, room.getId(), ex);
            chatMetrics.incrementWsBroadcastError(eventType.name());
        }
    }

    private static ChatRoomMemberDocument newActiveMember(
            ChatRoomDocument room, UUID accountId, UUID addedBy, ChatRoomRole role, Instant joinedAt) {
        ChatRoomMemberDocument member = new ChatRoomMemberDocument();
        member.setId(UUID.randomUUID());
        member.setRoomId(room.getId());
        member.setProjectId(room.getProjectId());
        member.setAccountId(accountId);
        member.setRoomRole(role);
        member.setStatus(ChatMemberStatus.ACTIVE);
        member.setAddedBy(addedBy);
        member.setLastReadSeq(Math.max(0L, room.getLastSeq()));
        member.setJoinedAt(joinedAt);
        return member;
    }

    private static String normalizeAndValidateName(String rawName) {
        if (rawName == null) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Channel name is required");
        }
        String trimmed = rawName.trim();
        if (trimmed.isEmpty() || trimmed.indexOf('\u0000') >= 0) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Channel name is invalid");
        }
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length > MAX_NAME_CODE_POINTS) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Channel name must not exceed 120 characters");
        }
        return trimmed;
    }

    private static String normalizeAndValidateDescription(String rawDescription) {
        if (rawDescription == null) {
            return null;
        }
        String trimmed = rawDescription.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.indexOf('\u0000') >= 0) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Channel description must not contain NUL bytes");
        }
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length > MAX_DESCRIPTION_CODE_POINTS) {
            throw new AppException(
                    ErrorCode.VALIDATION_FAILED, "Channel description must not exceed 500 characters");
        }
        return trimmed;
    }

    private static String normalizeIdempotencyKey(String rawKey) {
        return StringUtils.hasText(rawKey) ? rawKey.trim() : null;
    }

    private static void validatePagination(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new AppException(
                    ErrorCode.VALIDATION_FAILED, "Pagination requires page >= 0 and size between 1 and 50");
        }
    }

    private void publishRoomMetadataChanged(UUID roomId) {
        if (applicationEventPublisher != null && roomId != null) {
            applicationEventPublisher.publishEvent(new ChatRoomMetadataChangedEvent(roomId));
        }
    }
}
