package com.go.go.chat.listener;

import com.go.go.auth.contract.AccountDisabledEvent;
import com.go.go.chat.contract.ChatRoomMetadataChangedEvent;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.chat.websocket.ChatSessionRegistry;
import com.go.go.project.contract.ProjectArchivedEvent;
import com.go.go.project.contract.ProjectCreatedEvent;
import com.go.go.project.contract.ProjectMemberAddedEvent;
import com.go.go.project.contract.ProjectMembershipRevokedEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Listens asynchronously after PostgreSQL transaction commit to provision/sync Project Default Groups
 * (GOP-19) and enforce immediate revocation/archive sync across MongoDB and WebSockets (F07 / GOP-37).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatCoreEventListener {

    private static final int MIN_DEFAULT_GROUP_MEMBERS = 3;

    private final ChatRoomMemberRepository memberRepository;
    private final ChatRoomRepository roomRepository;
    private final ChatSessionRegistry sessionRegistry;
    private final ChatRealtimePublisher realtimePublisher;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Async("chatEventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onProjectCreated(ProjectCreatedEvent event) {
        if (event == null || event.projectId() == null || event.ownerAccountId() == null) {
            return;
        }
        if (roomRepository
                .findByProjectIdAndRoomTypeAndIsDefaultTrue(event.projectId(), ChatRoomType.GROUP)
                .isPresent()) {
            return;
        }

        Instant now = event.occurredAt() != null ? event.occurredAt() : Instant.now();
        UUID roomId = UUID.randomUUID();
        String baseName = event.projectName() != null && !event.projectName().isBlank()
                ? event.projectName().trim()
                : "Project";
        String defaultName = baseName.length() > 110 ? baseName.substring(0, 110) + " Group" : baseName + " Group";

        ChatRoomDocument defaultGroup = new ChatRoomDocument();
        defaultGroup.setId(roomId);
        defaultGroup.setRoomType(ChatRoomType.GROUP);
        defaultGroup.setProjectId(event.projectId());
        defaultGroup.setDefault(true);
        // Only the project owner exists at creation (< 3 members), so start in PENDING_ACTIVATION (GOP-19)
        defaultGroup.setStatus(ChatRoomStatus.PENDING_ACTIVATION);
        defaultGroup.setName(defaultName);
        defaultGroup.setDescription("Default group chat for project members");
        defaultGroup.setRequireApproval(false);
        defaultGroup.setLastSeq(0L);
        defaultGroup.setCreatedBy(event.ownerAccountId());
        defaultGroup.setCreatedAt(now);
        defaultGroup.setUpdatedAt(now);

        try {
            roomRepository.save(defaultGroup);
        } catch (DuplicateKeyException ex) {
            log.debug("Default group already exists for project={}", event.projectId());
            return;
        }

        ChatRoomMemberDocument ownerMember = new ChatRoomMemberDocument();
        ownerMember.setId(UUID.randomUUID());
        ownerMember.setRoomId(roomId);
        ownerMember.setProjectId(event.projectId());
        ownerMember.setAccountId(event.ownerAccountId());
        ownerMember.setRoomRole(ChatRoomRole.ADMIN);
        ownerMember.setStatus(ChatMemberStatus.ACTIVE);
        ownerMember.setAddedBy(event.ownerAccountId());
        ownerMember.setApprovedBy(event.ownerAccountId());
        ownerMember.setLastReadSeq(0L);
        ownerMember.setVisibleFromSeq(null);
        ownerMember.setJoinedAt(now);
        memberRepository.save(ownerMember);

        log.info("Provisioned default group room={} project={} status=PENDING_ACTIVATION",
                roomId, event.projectId());
    }

    @Async("chatEventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onProjectMemberAdded(ProjectMemberAddedEvent event) {
        if (event == null || event.projectId() == null || event.accountId() == null) {
            return;
        }
        ChatRoomDocument defaultGroup = roomRepository
                .findByProjectIdAndRoomTypeAndIsDefaultTrue(event.projectId(), ChatRoomType.GROUP)
                .orElse(null);
        if (defaultGroup == null || defaultGroup.isArchived()) {
            return;
        }

        Instant now = event.occurredAt() != null ? event.occurredAt() : Instant.now();
        UUID roomId = defaultGroup.getId();
        ChatRoomMemberDocument existing =
                memberRepository.findByRoomIdAndAccountId(roomId, event.accountId()).orElse(null);
        if (existing != null && existing.getStatus() == ChatMemberStatus.ACTIVE) {
            return;
        }

        ChatRoomMemberDocument member = existing != null ? existing : new ChatRoomMemberDocument();
        if (member.getId() == null) {
            member.setId(UUID.randomUUID());
            member.setRoomId(roomId);
            member.setProjectId(event.projectId());
            member.setAccountId(event.accountId());
            member.setRoomRole(ChatRoomRole.MEMBER);
        }
        member.setStatus(ChatMemberStatus.ACTIVE);
        member.setAddedBy(event.addedBy() != null ? event.addedBy() : defaultGroup.getCreatedBy());
        member.setApprovedBy(member.getAddedBy());
        member.setRemovedAt(null);
        member.setRemovedBy(null);
        member.setLastReadSeq(defaultGroup.getLastSeq());
        member.setVisibleFromSeq(null);
        member.setJoinedAt(now);
        memberRepository.save(member);

        long activeCount = memberRepository.countByRoomIdAndStatus(roomId, ChatMemberStatus.ACTIVE);
        if (activeCount >= MIN_DEFAULT_GROUP_MEMBERS && defaultGroup.getStatus() != ChatRoomStatus.ACTIVE) {
            defaultGroup.setStatus(ChatRoomStatus.ACTIVE);
            defaultGroup.setUpdatedAt(now);
            roomRepository.save(defaultGroup);
            applicationEventPublisher.publishEvent(new ChatRoomMetadataChangedEvent(defaultGroup.getId()));
        }

        realtimePublisher.publishToRoom(
                roomId,
                event.projectId(),
                new ChatEventPayload(
                        ChatEventType.MEMBER_ADDED,
                        roomId,
                        event.projectId(),
                        now,
                        Map.of(
                                "accountId", event.accountId(),
                                "roomRole", member.getRoomRole().name())));
    }

    @Async("chatEventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onProjectMembershipRevoked(ProjectMembershipRevokedEvent event) {
        if (event == null || event.projectId() == null || event.accountId() == null) {
            return;
        }
        Instant now = event.occurredAt() != null ? event.occurredAt() : Instant.now();
        List<ChatRoomMemberDocument> memberships = memberRepository.findByAccountIdAndStatusInAndProjectId(
                event.accountId(),
                List.of(ChatMemberStatus.ACTIVE, ChatMemberStatus.PENDING_APPROVAL),
                event.projectId());

        for (ChatRoomMemberDocument membership : memberships) {
            UUID roomId = membership.getRoomId();
            ChatRoomDocument room = roomRepository.findById(roomId).orElse(null);
            if (room != null && room.getRoomType() == ChatRoomType.CHANNEL) {
                // Project Channels are synchronized by ChatProjectChannelEventListener.
                continue;
            }

            boolean wasActive = membership.getStatus() == ChatMemberStatus.ACTIVE;
            boolean wasAdmin = membership.getRoomRole() == ChatRoomRole.ADMIN;
            membership.setStatus(ChatMemberStatus.REMOVED);
            membership.setRemovedAt(now);
            membership.setRemovedBy(event.revokedBy());
            memberRepository.save(membership);

            if (wasActive) {
                reconcileGroupOnMemberRemoval(roomId, event.projectId(), event.revokedBy(), wasAdmin, now);
                realtimePublisher.publishToRoom(
                        roomId,
                        event.projectId(),
                        new ChatEventPayload(
                                ChatEventType.MEMBER_REMOVED,
                                roomId,
                                event.projectId(),
                                now,
                                Map.of("accountId", event.accountId())));
            }
            sessionRegistry.revokeRoomAccess(
                    event.accountId(), roomId, event.projectId(), "PROJECT_MEMBERSHIP_REVOKED");
        }
    }

    @Async("chatEventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onAccountDisabled(AccountDisabledEvent event) {
        if (event == null || event.accountId() == null) {
            return;
        }
        sessionRegistry.revokeAllSessions(event.accountId(), "ACCOUNT_DISABLED");
    }

    @Async("chatEventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onProjectArchived(ProjectArchivedEvent event) {
        if (event == null || event.projectId() == null) {
            return;
        }
        Instant now = event.occurredAt() != null ? event.occurredAt() : Instant.now();
        List<ChatRoomDocument> openRooms = roomRepository.findByProjectIdAndArchivedAtIsNull(event.projectId());
        for (ChatRoomDocument room : openRooms) {
            room.setStatus(ChatRoomStatus.ARCHIVED);
            room.setArchivedAt(now);
            room.setArchivedBy(event.archivedBy());
            room.setUpdatedAt(now);
            roomRepository.save(room);
            applicationEventPublisher.publishEvent(new ChatRoomMetadataChangedEvent(room.getId()));
            if (room.getRoomType() == ChatRoomType.CHANNEL) {
                realtimePublisher.publishToRoom(
                        room.getId(),
                        event.projectId(),
                        new ChatEventPayload(
                                ChatEventType.CHANNEL_ARCHIVED,
                                room.getId(),
                                event.projectId(),
                                now,
                                Map.of("archived", true, "reason", "PROJECT_ARCHIVED")));
            }
        }
        log.info("Synchronized project archive to {} chat rooms in project={}", openRooms.size(), event.projectId());
    }

    private void reconcileGroupOnMemberRemoval(
            UUID roomId, UUID projectId, UUID actorId, boolean wasAdmin, Instant now) {
        ChatRoomDocument room = roomRepository.findById(roomId).orElse(null);
        if (room == null || room.getRoomType() != ChatRoomType.GROUP || room.isArchived()) {
            return;
        }
        List<ChatRoomMemberDocument> remainingActive =
                memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(roomId, ChatMemberStatus.ACTIVE);

        if (wasAdmin && !remainingActive.isEmpty()
                && remainingActive.stream().noneMatch(m -> m.getRoomRole() == ChatRoomRole.ADMIN)) {
            ChatRoomMemberDocument successor = remainingActive.getFirst();
            successor.setRoomRole(ChatRoomRole.ADMIN);
            memberRepository.save(successor);
            realtimePublisher.publishToRoom(
                    roomId,
                    projectId,
                    new ChatEventPayload(
                            ChatEventType.GROUP_ADMIN_TRANSFERRED,
                            roomId,
                            projectId,
                            now,
                            Map.of("newAdminAccountId", successor.getAccountId())));
        }

        if (room.isDefault()) {
            if (remainingActive.size() < MIN_DEFAULT_GROUP_MEMBERS && room.getStatus() == ChatRoomStatus.ACTIVE) {
                room.setStatus(ChatRoomStatus.SUSPENDED_MIN_MEMBERS);
                room.setUpdatedAt(now);
                roomRepository.save(room);
                applicationEventPublisher.publishEvent(new ChatRoomMetadataChangedEvent(room.getId()));
            }
            return;
        }

        if (remainingActive.size() < MIN_DEFAULT_GROUP_MEMBERS) {
            room.setStatus(ChatRoomStatus.ARCHIVED);
            room.setArchivedAt(now);
            room.setArchivedBy(actorId);
            room.setUpdatedAt(now);
            roomRepository.save(room);
            applicationEventPublisher.publishEvent(new ChatRoomMetadataChangedEvent(room.getId()));
        }
    }
}
