package com.go.go.chat.service;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatGroupInviteProperties;
import com.go.go.chat.dto.ChatGroupInviteLinkResponse;
import com.go.go.chat.dto.ChatGroupInvitePreviewResponse;
import com.go.go.chat.dto.ChatGroupJoinPreviewResponse;
import com.go.go.chat.dto.ChatRoomMemberResponse;
import com.go.go.chat.dto.CreateGroupInviteLinkRequest;
import com.go.go.chat.entities.ChatGroupInviteLinkDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatGroupInviteLinkStatus;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatGroupInviteLinkRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.common.ErrorCode;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.FieldValidationException;
import com.go.go.exception.MembershipForbiddenException;
import com.go.go.exception.ResourceNotFoundException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Manages tokenized Group Chat Invitation Links with configurable expiry, atomic usage caps,
 * revocation, Project/Global membership rules, and rate limiting ({@code GOP-50 / US-CHAT-V2-12}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatGroupInviteServiceImpl implements ChatGroupInviteService {

    private static final int TOKEN_BYTE_LENGTH = 32;
    private static final int TOKEN_PREFIX_LENGTH = 8;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final ChatAccessPolicy chatAccessPolicy;
    private final ChatGroupService chatGroupService;
    private final ChatRoomRepository roomRepository;
    private final ChatRoomMemberRepository memberRepository;
    private final ChatGroupInviteLinkRepository inviteLinkRepository;
    private final MongoOperations mongoOperations;
    private final AccountQueryService accountQueryService;
    private final ChatGroupInviteProperties inviteProperties;
    private final ChatInviteRateLimiter rateLimiter;

    @Override
    public ChatGroupInviteLinkResponse createInviteLink(
            UUID projectId, UUID groupId, CreateGroupInviteLinkRequest request, UUID actorId) {
        rateLimiter.checkCreateLimit(actorId);
        AuthorizedRoomContext context = authorizeGroupAdmin(projectId, groupId, actorId, true);
        ChatRoomDocument room = context.room();
        requireInvitableGroup(room);

        Instant now = Instant.now();
        Instant expiresAt = resolveExpiresAt(request, now);
        Integer maxUses = resolveMaxUses(request);

        List<ChatGroupInviteLinkDocument> existingLinks = inviteLinkRepository.findByRoomIdOrderByCreatedAtDesc(groupId);
        long activeCount = existingLinks.stream()
                .filter(link -> resolveEffectiveStatus(link, now) == ChatGroupInviteLinkStatus.ACTIVE)
                .count();
        if (activeCount >= inviteProperties.getMaxActiveLinksPerGroup()) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT,
                    "Maximum active invitation links reached for this group. Revoke an existing link first.");
        }

        String rawToken = generateRawToken();
        ChatGroupInviteLinkDocument link = new ChatGroupInviteLinkDocument();
        link.setId(UUID.randomUUID());
        link.setRoomId(groupId);
        link.setProjectId(room.getProjectId());
        link.setTokenHash(hashToken(rawToken));
        link.setTokenPrefix(buildTokenPrefix(rawToken));
        link.setCreatedBy(actorId);
        link.setCreatedAt(now);
        link.setExpiresAt(expiresAt);
        link.setMaxUses(maxUses);
        link.setUsedCount(0);
        link.setStatus(ChatGroupInviteLinkStatus.ACTIVE);

        ChatGroupInviteLinkDocument saved = inviteLinkRepository.save(link);
        log.info("Created group invite link linkId={} for roomId={} by actorId={}", saved.getId(), groupId, actorId);

        Map<UUID, AccountSummary> summaries = accountQueryService.findAccountSummariesByIds(List.of(actorId));
        AccountSummary creator = summaries.get(actorId);
        return toLinkResponse(
                saved,
                ChatGroupInviteLinkStatus.ACTIVE,
                rawToken,
                "/chat/invite/" + rawToken,
                creator != null ? creator.displayName() : null);
    }

    @Override
    public List<ChatGroupInviteLinkResponse> listInviteLinks(UUID projectId, UUID groupId, UUID actorId) {
        authorizeGroupAdmin(projectId, groupId, actorId, false);
        Instant now = Instant.now();
        List<ChatGroupInviteLinkDocument> links = inviteLinkRepository.findByRoomIdOrderByCreatedAtDesc(groupId);
        if (links.isEmpty()) {
            return List.of();
        }
        List<UUID> creatorIds = links.stream()
                .map(ChatGroupInviteLinkDocument::getCreatedBy)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<UUID, AccountSummary> summaries = creatorIds.isEmpty()
                ? Map.of()
                : accountQueryService.findAccountSummariesByIds(creatorIds);

        return links.stream()
                .map(link -> {
                    ChatGroupInviteLinkStatus effectiveStatus = resolveEffectiveStatus(link, now);
                    AccountSummary creator = summaries.get(link.getCreatedBy());
                    return toLinkResponse(
                            link,
                            effectiveStatus,
                            null,
                            null,
                            creator != null ? creator.displayName() : null);
                })
                .toList();
    }

    @Override
    public ChatGroupInviteLinkResponse revokeInviteLink(UUID projectId, UUID groupId, UUID linkId, UUID actorId) {
        authorizeGroupAdmin(projectId, groupId, actorId, true);
        ChatGroupInviteLinkDocument link = inviteLinkRepository
                .findByIdAndRoomId(linkId, groupId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.INVITE_LINK_NOT_FOUND, "Group invitation link not found"));

        Instant now = Instant.now();
        if (link.getStatus() != ChatGroupInviteLinkStatus.REVOKED) {
            link.setStatus(ChatGroupInviteLinkStatus.REVOKED);
            link.setRevokedAt(now);
            link.setRevokedBy(actorId);
            link = inviteLinkRepository.save(link);
            log.info("Revoked group invite link linkId={} for roomId={} by actorId={}", linkId, groupId, actorId);
        }

        Map<UUID, AccountSummary> summaries = link.getCreatedBy() != null
                ? accountQueryService.findAccountSummariesByIds(List.of(link.getCreatedBy()))
                : Map.of();
        AccountSummary creator = summaries.get(link.getCreatedBy());
        return toLinkResponse(
                link,
                ChatGroupInviteLinkStatus.REVOKED,
                null,
                null,
                creator != null ? creator.displayName() : null);
    }

    @Override
    public ChatGroupInvitePreviewResponse previewInviteByToken(String rawToken, UUID actorId) {
        rateLimiter.checkRedeemLimit(actorId);
        chatAccessPolicy.requireEnabledCaller(actorId);

        ChatGroupInviteLinkDocument link = loadLinkByRawToken(rawToken);
        Instant now = Instant.now();
        ensureLinkUsable(link, now);

        ChatRoomDocument room = loadGroupRoomById(link.getRoomId());
        requireInvitableGroup(room);
        requireProjectMembershipForInvite(room.getProjectId(), actorId);

        ChatGroupJoinPreviewResponse basePreview =
                chatGroupService.getJoinPreview(room.getProjectId(), room.getId(), actorId);
        return new ChatGroupInvitePreviewResponse(
                basePreview.roomId(),
                basePreview.projectId(),
                basePreview.name(),
                basePreview.description(),
                basePreview.memberCount(),
                basePreview.requireApproval(),
                basePreview.archived(),
                basePreview.defaultGroup(),
                basePreview.membershipStatus(),
                basePreview.avatarUrl(),
                link.getExpiresAt(),
                link.getMaxUses(),
                link.getUsedCount());
    }

    @Override
    public ChatRoomMemberResponse redeemInviteByToken(String rawToken, UUID actorId) {
        rateLimiter.checkRedeemLimit(actorId);
        chatAccessPolicy.requireEnabledCaller(actorId);

        ChatGroupInviteLinkDocument link = loadLinkByRawToken(rawToken);
        Instant now = Instant.now();
        ensureLinkUsable(link, now);

        ChatRoomDocument room = loadGroupRoomById(link.getRoomId());
        requireInvitableGroup(room);
        requireProjectMembershipForInvite(room.getProjectId(), actorId);

        // Prevent duplicate active or pending memberships without consuming an invite use slot (AC-12).
        ChatRoomMemberDocument existingMember =
                memberRepository.findByRoomIdAndAccountId(room.getId(), actorId).orElse(null);
        if (existingMember != null) {
            if (existingMember.getStatus() == ChatMemberStatus.ACTIVE) {
                throw new BusinessConflictException(
                        ErrorCode.MEMBERSHIP_ALREADY_EXISTS,
                        "Account is already an active member of this group");
            }
            if (existingMember.getStatus() == ChatMemberStatus.PENDING_APPROVAL) {
                throw new BusinessConflictException(
                        ErrorCode.RESOURCE_CONFLICT,
                        "A join request is already pending approval for this account");
            }
        }

        ChatGroupInviteLinkDocument reservedLink = reserveUseSlotAtomically(link, now);
        try {
            ChatRoomMemberResponse joined = chatGroupService.joinGroupByLink(room.getProjectId(), room.getId(), actorId);
            if (reservedLink.getMaxUses() != null
                    && reservedLink.getUsedCount() >= reservedLink.getMaxUses()) {
                markExhaustedIfActive(reservedLink.getId());
            }
            return joined;
        } catch (RuntimeException ex) {
            rollbackReservedUseSlot(reservedLink);
            throw ex;
        }
    }

    private AuthorizedRoomContext authorizeGroupAdmin(
            UUID projectId, UUID groupId, UUID actorId, boolean requireWritable) {
        if (projectId != null) {
            AuthorizedRoomContext ctx =
                    chatAccessPolicy.requireGroupAdmin(projectId, groupId, actorId, requireWritable);
            ChatRoomDocument room = ctx.room();
            if (room == null || room.getRoomType() != ChatRoomType.GROUP || !projectId.equals(room.getProjectId())) {
                throw new ResourceNotFoundException("Group chat not found in project");
            }
            return ctx;
        }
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
        if (member.getRoomRole() != ChatRoomRole.ADMIN) {
            throw new MembershipForbiddenException(
                    ErrorCode.PROJECT_ACCESS_DENIED, "Only Group Admin can perform this action");
        }
        return new AuthorizedRoomContext(room, member, null);
    }

    private void requireProjectMembershipForInvite(UUID projectId, UUID actorId) {
        if (projectId == null) {
            return;
        }
        try {
            chatAccessPolicy.requireProjectReadAccess(projectId, actorId);
        } catch (ResourceNotFoundException ex) {
            throw new MembershipForbiddenException(
                    ErrorCode.PROJECT_ACCESS_DENIED,
                    "Active project membership is required for this group invitation link");
        }
    }

    private ChatRoomDocument loadGroupRoomById(UUID roomId) {
        ChatRoomDocument room = roomRepository
                .findById(roomId)
                .orElseThrow(() -> new ResourceNotFoundException("Group chat not found"));
        if (room.getRoomType() != ChatRoomType.GROUP) {
            throw new ResourceNotFoundException("Group chat not found");
        }
        return room;
    }

    private void requireInvitableGroup(ChatRoomDocument room) {
        if (room.isDefault()) {
            throw new BusinessConflictException(
                    ErrorCode.RESOURCE_CONFLICT, "Default project groups sync automatically with project membership");
        }
        if (room.isArchived()) {
            throw new BusinessConflictException(ErrorCode.GROUP_ARCHIVED, "Group chat is archived");
        }
    }

    private ChatGroupInviteLinkDocument loadLinkByRawToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new ResourceNotFoundException(ErrorCode.INVITE_LINK_NOT_FOUND, "Group invitation link not found");
        }
        String tokenHash = hashToken(rawToken.trim());
        return inviteLinkRepository
                .findByTokenHash(tokenHash)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.INVITE_LINK_NOT_FOUND, "Group invitation link not found"));
    }

    private void ensureLinkUsable(ChatGroupInviteLinkDocument link, Instant now) {
        ChatGroupInviteLinkStatus effective = resolveEffectiveStatus(link, now);
        switch (effective) {
            case REVOKED -> throw new BusinessConflictException(
                    ErrorCode.INVITE_LINK_REVOKED, "This invitation link has been revoked");
            case EXPIRED -> throw new BusinessConflictException(
                    ErrorCode.INVITE_LINK_EXPIRED, "This invitation link has expired");
            case EXHAUSTED -> throw new BusinessConflictException(
                    ErrorCode.INVITE_LINK_EXHAUSTED, "This invitation link has reached its maximum number of uses");
            case ACTIVE -> {
                // usable
            }
        }
    }

    private ChatGroupInviteLinkDocument reserveUseSlotAtomically(ChatGroupInviteLinkDocument link, Instant now) {
        Query query = new Query()
                .addCriteria(Criteria.where("_id").is(link.getId()))
                .addCriteria(Criteria.where("status").is(ChatGroupInviteLinkStatus.ACTIVE));
        if (link.getExpiresAt() != null) {
            query.addCriteria(Criteria.where("expiresAt").gt(now));
        }
        if (link.getMaxUses() != null) {
            query.addCriteria(Criteria.where("usedCount").lt(link.getMaxUses()));
        }

        ChatGroupInviteLinkDocument updated = mongoOperations.findAndModify(
                query,
                new Update().inc("usedCount", 1),
                FindAndModifyOptions.options().returnNew(true),
                ChatGroupInviteLinkDocument.class);
        if (updated == null) {
            ChatGroupInviteLinkDocument latest = inviteLinkRepository
                    .findById(link.getId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            ErrorCode.INVITE_LINK_NOT_FOUND, "Group invitation link not found"));
            ensureLinkUsable(latest, Instant.now());
            throw new BusinessConflictException(
                    ErrorCode.INVITE_LINK_EXHAUSTED, "This invitation link is no longer available");
        }
        return updated;
    }

    private void markExhaustedIfActive(UUID linkId) {
        mongoOperations.updateFirst(
                Query.query(Criteria.where("_id").is(linkId).and("status").is(ChatGroupInviteLinkStatus.ACTIVE)),
                new Update().set("status", ChatGroupInviteLinkStatus.EXHAUSTED),
                ChatGroupInviteLinkDocument.class);
    }

    private void rollbackReservedUseSlot(ChatGroupInviteLinkDocument reservedLink) {
        Update rollback = new Update().inc("usedCount", -1);
        mongoOperations.updateFirst(
                Query.query(Criteria.where("_id").is(reservedLink.getId()).and("usedCount").gt(0)),
                rollback,
                ChatGroupInviteLinkDocument.class);
    }

    private Instant resolveExpiresAt(CreateGroupInviteLinkRequest request, Instant now) {
        if (request != null && Boolean.TRUE.equals(request.neverExpires())) {
            return null;
        }
        int minutes = (request != null && request.expiresInMinutes() != null)
                ? request.expiresInMinutes()
                : inviteProperties.getDefaultExpiryMinutes();
        if (minutes < 1 || minutes > inviteProperties.getMaxExpiryMinutes()) {
            throw new FieldValidationException(
                    "expiresInMinutes",
                    "expiresInMinutes must be between 1 and " + inviteProperties.getMaxExpiryMinutes());
        }
        return now.plus(Duration.ofMinutes(minutes));
    }

    private Integer resolveMaxUses(CreateGroupInviteLinkRequest request) {
        if (request == null || request.maxUses() == null) {
            return null;
        }
        int maxUses = request.maxUses();
        if (maxUses < 1 || maxUses > inviteProperties.getMaxAllowedUses()) {
            throw new FieldValidationException(
                    "maxUses",
                    "maxUses must be between 1 and " + inviteProperties.getMaxAllowedUses());
        }
        return maxUses;
    }

    private static ChatGroupInviteLinkStatus resolveEffectiveStatus(ChatGroupInviteLinkDocument link, Instant now) {
        if (link.getStatus() == ChatGroupInviteLinkStatus.REVOKED) {
            return ChatGroupInviteLinkStatus.REVOKED;
        }
        if (link.getExpiresAt() != null && !link.getExpiresAt().isAfter(now)) {
            return ChatGroupInviteLinkStatus.EXPIRED;
        }
        if (link.getMaxUses() != null && link.getUsedCount() >= link.getMaxUses()) {
            return ChatGroupInviteLinkStatus.EXHAUSTED;
        }
        return link.getStatus() != null ? link.getStatus() : ChatGroupInviteLinkStatus.ACTIVE;
    }

    private static ChatGroupInviteLinkResponse toLinkResponse(
            ChatGroupInviteLinkDocument doc,
            ChatGroupInviteLinkStatus effectiveStatus,
            String rawToken,
            String invitePath,
            String creatorDisplayName) {
        return new ChatGroupInviteLinkResponse(
                doc.getId(),
                doc.getRoomId(),
                doc.getProjectId(),
                doc.getTokenPrefix(),
                rawToken,
                invitePath,
                doc.getCreatedBy(),
                creatorDisplayName,
                doc.getCreatedAt(),
                doc.getExpiresAt(),
                doc.getMaxUses(),
                doc.getUsedCount(),
                effectiveStatus.name(),
                doc.getRevokedAt(),
                doc.getRevokedBy());
    }

    private static String generateRawToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hashToken(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", ex);
        }
    }

    private static String buildTokenPrefix(String rawToken) {
        String safePrefix = rawToken.length() > TOKEN_PREFIX_LENGTH
                ? rawToken.substring(0, TOKEN_PREFIX_LENGTH)
                : rawToken;
        return safePrefix + "…";
    }
}
