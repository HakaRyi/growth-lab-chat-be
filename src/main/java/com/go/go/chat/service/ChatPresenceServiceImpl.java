package com.go.go.chat.service;

import com.go.go.chat.config.ChatPresenceProperties;
import com.go.go.chat.dto.ChatAccountPresenceResponse;
import com.go.go.chat.dto.ChatMyPresenceSettingsResponse;
import com.go.go.chat.dto.ChatPresenceEventData;
import com.go.go.chat.entities.ChatAccountPresenceDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatPresenceLastSeenPolicy;
import com.go.go.chat.enums.ChatPresenceStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.presence.ChatPresenceSessionStore;
import com.go.go.chat.presence.ChatPresenceSessionStore.SessionTransition;
import com.go.go.chat.repository.ChatAccountPresenceRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.project.contract.ProjectMembershipQueryService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Implements multi-device account Presence with Heartbeat/TTL, Last Seen persistence,
 * Project/Group visibility enforcement (excluding DM per D-V2-08), and user privacy mode.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatPresenceServiceImpl implements ChatPresenceService {

    private final ChatPresenceSessionStore sessionStore;
    private final ChatAccountPresenceRepository accountPresenceRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatRoomRepository chatRoomRepository;
    private final ProjectMembershipQueryService projectMembershipQueryService;
    private final ChatAccessPolicy chatAccessPolicy;
    private final ChatPresenceProperties presenceProperties;
    private final ObjectProvider<ChatRealtimePublisher> chatRealtimePublisherProvider;
    private final Clock clock = Clock.systemUTC();

    @Override
    public void handleSessionConnected(UUID accountId, String sessionId) {
        handleHeartbeat(accountId, sessionId);
    }

    @Override
    public void handleHeartbeat(UUID accountId, String sessionId) {
        if (accountId == null || sessionId == null || sessionId.isBlank()) {
            return;
        }
        Instant now = Instant.now(clock);
        Duration sessionTtl = Duration.ofSeconds(Math.max(5L, presenceProperties.getSessionTtlSeconds()));
        SessionTransition transition = sessionStore.recordHeartbeat(accountId, sessionId, now, sessionTtl);
        if (!transition.transitionedToOnline()) {
            return;
        }

        ChatAccountPresenceDocument accountPresence = loadOrDefaultPresence(accountId, now);
        if (!accountPresence.isHidden()) {
            broadcastPresenceUpdate(accountId, ChatPresenceStatus.ONLINE, null, now);
        }
    }

    @Override
    public void handleSessionDisconnected(UUID accountId, String sessionId) {
        if (accountId == null || sessionId == null || sessionId.isBlank()) {
            return;
        }
        Instant now = Instant.now(clock);
        SessionTransition transition = sessionStore.removeSession(accountId, sessionId, now);
        if (transition.transitionedToOffline()) {
            markAccountOffline(accountId, now);
        }
    }

    @Override
    @Scheduled(fixedDelayString = "${app.chat.presence.cleanup-interval-ms:15000}")
    public void sweepExpiredSessions() {
        Instant now = Instant.now(clock);
        Set<UUID> expiredAccountIds = sessionStore.sweepExpiredAccounts(now);
        for (UUID expiredAccountId : expiredAccountIds) {
            markAccountOffline(expiredAccountId, now);
        }
    }

    @Override
    public List<ChatAccountPresenceResponse> getVisiblePresence(
            UUID viewerAccountId, Collection<UUID> targetAccountIds) {
        chatAccessPolicy.requireEnabledCaller(viewerAccountId);
        if (targetAccountIds == null || targetAccountIds.isEmpty()) {
            return List.of();
        }

        Set<UUID> uniqueRequestedIds = new LinkedHashSet<>(targetAccountIds);
        Set<UUID> allowedPeerIds = resolveAllowedPeers(viewerAccountId);
        List<UUID> visibleTargetIds = uniqueRequestedIds.stream()
                .filter(targetId -> targetId != null
                        && (targetId.equals(viewerAccountId) || allowedPeerIds.contains(targetId)))
                .toList();

        if (visibleTargetIds.isEmpty()) {
            return List.of();
        }

        Map<UUID, ChatAccountPresenceDocument> presenceByAccountId = new HashMap<>();
        for (ChatAccountPresenceDocument accountPresence :
                accountPresenceRepository.findAllByAccountIdIn(visibleTargetIds)) {
            presenceByAccountId.put(accountPresence.getAccountId(), accountPresence);
        }

        Instant now = Instant.now(clock);
        List<ChatAccountPresenceResponse> results = new ArrayList<>(visibleTargetIds.size());
        for (UUID targetAccountId : visibleTargetIds) {
            ChatAccountPresenceDocument accountPresence = presenceByAccountId.get(targetAccountId);
            boolean isSelf = targetAccountId.equals(viewerAccountId);
            boolean isHiddenForViewer = !isSelf && accountPresence != null && accountPresence.isHidden();
            if (isHiddenForViewer) {
                results.add(new ChatAccountPresenceResponse(
                        targetAccountId,
                        presenceProperties.getHiddenDisplayMode().toPresenceStatus(),
                        null));
                continue;
            }

            boolean isOnline = sessionStore.countActiveSessions(targetAccountId, now) > 0;
            if (isOnline) {
                results.add(new ChatAccountPresenceResponse(targetAccountId, ChatPresenceStatus.ONLINE, null));
            } else {
                Instant rawLastSeenAt = accountPresence != null ? accountPresence.getLastSeenAt() : null;
                results.add(new ChatAccountPresenceResponse(
                        targetAccountId,
                        ChatPresenceStatus.OFFLINE,
                        applyLastSeenPolicy(rawLastSeenAt)));
            }
        }
        return results;
    }

    @Override
    public ChatMyPresenceSettingsResponse getMyPresenceSettings(UUID callerAccountId) {
        chatAccessPolicy.requireEnabledCaller(callerAccountId);
        Instant now = Instant.now(clock);
        ChatAccountPresenceDocument accountPresence = loadOrDefaultPresence(callerAccountId, now);
        int activeSessionCount = sessionStore.countActiveSessions(callerAccountId, now);
        return new ChatMyPresenceSettingsResponse(
                callerAccountId,
                accountPresence.isHidden(),
                presenceProperties.getHiddenDisplayMode(),
                applyLastSeenPolicy(accountPresence.getLastSeenAt()),
                activeSessionCount);
    }

    @Override
    public ChatMyPresenceSettingsResponse updateMyPresenceSettings(UUID callerAccountId, boolean hidden) {
        chatAccessPolicy.requireEnabledCaller(callerAccountId);
        Instant now = Instant.now(clock);
        ChatAccountPresenceDocument accountPresence = loadOrDefaultPresence(callerAccountId, now);
        boolean statusChanged = accountPresence.isHidden() != hidden;
        accountPresence.setHidden(hidden);
        accountPresence.setUpdatedAt(now);
        ChatAccountPresenceDocument savedPresence = accountPresenceRepository.save(accountPresence);

        int activeSessionCount = sessionStore.countActiveSessions(callerAccountId, now);
        if (statusChanged) {
            if (hidden) {
                broadcastPresenceUpdate(
                        callerAccountId,
                        presenceProperties.getHiddenDisplayMode().toPresenceStatus(),
                        null,
                        now);
            } else if (activeSessionCount > 0) {
                broadcastPresenceUpdate(callerAccountId, ChatPresenceStatus.ONLINE, null, now);
            } else {
                broadcastPresenceUpdate(
                        callerAccountId,
                        ChatPresenceStatus.OFFLINE,
                        applyLastSeenPolicy(savedPresence.getLastSeenAt()),
                        now);
            }
        }

        return new ChatMyPresenceSettingsResponse(
                callerAccountId,
                savedPresence.isHidden(),
                presenceProperties.getHiddenDisplayMode(),
                applyLastSeenPolicy(savedPresence.getLastSeenAt()),
                activeSessionCount);
    }

    private void markAccountOffline(UUID accountId, Instant now) {
        ChatAccountPresenceDocument accountPresence = loadOrDefaultPresence(accountId, now);
        accountPresence.setLastSeenAt(now);
        accountPresence.setUpdatedAt(now);
        ChatAccountPresenceDocument savedPresence = accountPresenceRepository.save(accountPresence);

        if (!savedPresence.isHidden()) {
            broadcastPresenceUpdate(
                    accountId,
                    ChatPresenceStatus.OFFLINE,
                    applyLastSeenPolicy(savedPresence.getLastSeenAt()),
                    now);
        }
    }

    private ChatAccountPresenceDocument loadOrDefaultPresence(UUID accountId, Instant now) {
        return accountPresenceRepository.findById(accountId).orElseGet(() -> {
            ChatAccountPresenceDocument freshPresence = new ChatAccountPresenceDocument();
            freshPresence.setAccountId(accountId);
            freshPresence.setHidden(false);
            freshPresence.setLastSeenAt(null);
            freshPresence.setUpdatedAt(now);
            return freshPresence;
        });
    }

    private Instant applyLastSeenPolicy(Instant lastSeenAt) {
        if (lastSeenAt == null || presenceProperties.getLastSeenPolicy() == ChatPresenceLastSeenPolicy.DISABLED) {
            return null;
        }
        return lastSeenAt;
    }

    /**
     * Resolves all active peer account IDs sharing at least one Project, Group, or DM room with {@code accountId}.
     */
    private Set<UUID> resolveAllowedPeers(UUID accountId) {
        Set<UUID> allowedPeers = new HashSet<>();

        Set<UUID> activeProjectIds = projectMembershipQueryService.findActiveProjectIdsByAccountId(accountId);
        if (!activeProjectIds.isEmpty()) {
            allowedPeers.addAll(projectMembershipQueryService.findActiveMemberAccountIdsInProjects(activeProjectIds));
        }

        List<ChatRoomMemberDocument> activeRoomMemberships =
                chatRoomMemberRepository.findByAccountIdAndStatus(accountId, ChatMemberStatus.ACTIVE);
        if (!activeRoomMemberships.isEmpty()) {
            Set<UUID> candidateRoomIds = activeRoomMemberships.stream()
                    .map(ChatRoomMemberDocument::getRoomId)
                    .collect(Collectors.toSet());
            List<ChatRoomDocument> sharedRooms = chatRoomRepository.findByIdInAndRoomTypeIn(
                    candidateRoomIds, List.of(ChatRoomType.GROUP, ChatRoomType.DM));
            if (!sharedRooms.isEmpty()) {
                Set<UUID> sharedRoomIds = sharedRooms.stream()
                        .map(ChatRoomDocument::getId)
                        .collect(Collectors.toSet());
                List<ChatRoomMemberDocument> roomPeers =
                        chatRoomMemberRepository.findByRoomIdInAndStatus(sharedRoomIds, ChatMemberStatus.ACTIVE);
                for (ChatRoomMemberDocument roomPeer : roomPeers) {
                    if (roomPeer.getAccountId() != null) {
                        allowedPeers.add(roomPeer.getAccountId());
                    }
                }
            }
        }

        allowedPeers.remove(accountId);
        return allowedPeers;
    }

    private void broadcastPresenceUpdate(
            UUID subjectAccountId, ChatPresenceStatus status, Instant visibleLastSeenAt, Instant occurredAt) {
        ChatRealtimePublisher realtimePublisher = chatRealtimePublisherProvider.getIfAvailable();
        if (realtimePublisher == null) {
            return;
        }
        Set<UUID> allowedObservers = resolveAllowedPeers(subjectAccountId);
        if (allowedObservers.isEmpty()) {
            return;
        }
        ChatEventPayload presenceEvent = new ChatEventPayload(
                ChatEventType.PRESENCE_UPDATED,
                null,
                null,
                occurredAt,
                new ChatPresenceEventData(subjectAccountId, status, visibleLastSeenAt));

        for (UUID observerAccountId : allowedObservers) {
            try {
                realtimePublisher.publishToUser(observerAccountId, presenceEvent);
            } catch (RuntimeException ex) {
                log.warn(
                        "Failed to push PRESENCE_UPDATED for subject={} observer={}: {}",
                        subjectAccountId,
                        observerAccountId,
                        ex.getMessage());
            }
        }
    }
}
