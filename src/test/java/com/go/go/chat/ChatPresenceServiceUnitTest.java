package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.chat.config.ChatPresenceProperties;
import com.go.go.chat.dto.ChatAccountPresenceResponse;
import com.go.go.chat.dto.ChatMyPresenceSettingsResponse;
import com.go.go.chat.dto.ChatPresenceEventData;
import com.go.go.chat.entities.ChatAccountPresenceDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatPresenceHiddenDisplayMode;
import com.go.go.chat.enums.ChatPresenceLastSeenPolicy;
import com.go.go.chat.enums.ChatPresenceStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.presence.ChatPresenceSessionStore;
import com.go.go.chat.presence.InMemoryChatPresenceSessionStore;
import com.go.go.chat.repository.ChatAccountPresenceRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.service.ChatPresenceServiceImpl;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.project.contract.ProjectMembershipQueryService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

/** Unit tests covering US-CHAT-V2-08 AC-01 through AC-12. */
class ChatPresenceServiceUnitTest {

    private ChatPresenceSessionStore sessionStore;
    private ChatAccountPresenceRepository accountPresenceRepository;
    private ChatRoomMemberRepository chatRoomMemberRepository;
    private ChatRoomRepository chatRoomRepository;
    private ProjectMembershipQueryService projectMembershipQueryService;
    private ChatAccessPolicy chatAccessPolicy;
    private ChatPresenceProperties presenceProperties;
    private ChatRealtimePublisher realtimePublisher;
    private ChatPresenceServiceImpl chatPresenceService;

    private final UUID subjectAccountId = UUID.randomUUID();
    private final UUID projectPeerId = UUID.randomUUID();
    private final UUID groupPeerId = UUID.randomUUID();
    private final UUID dmPeerId = UUID.randomUUID();
    private final UUID strangerAccountId = UUID.randomUUID();
    private final UUID removedGroupPeerId = UUID.randomUUID();

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        sessionStore = new InMemoryChatPresenceSessionStore();
        accountPresenceRepository = mock(ChatAccountPresenceRepository.class);
        chatRoomMemberRepository = mock(ChatRoomMemberRepository.class);
        chatRoomRepository = mock(ChatRoomRepository.class);
        projectMembershipQueryService = mock(ProjectMembershipQueryService.class);
        chatAccessPolicy = mock(ChatAccessPolicy.class);
        presenceProperties = new ChatPresenceProperties();
        realtimePublisher = mock(ChatRealtimePublisher.class);

        ObjectProvider<ChatRealtimePublisher> publisherProvider = mock(ObjectProvider.class);
        when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);

        when(accountPresenceRepository.findById(any())).thenReturn(Optional.empty());
        when(accountPresenceRepository.findAllByAccountIdIn(any())).thenReturn(List.of());
        when(accountPresenceRepository.save(any(ChatAccountPresenceDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        chatPresenceService = new ChatPresenceServiceImpl(
                sessionStore,
                accountPresenceRepository,
                chatRoomMemberRepository,
                chatRoomRepository,
                projectMembershipQueryService,
                chatAccessPolicy,
                presenceProperties,
                publisherProvider);
    }

    @Test
    void multiDeviceSessionsKeepAccountOnlineUntilLastDeviceDisconnects() {
        configureSharedProjectAndGroupPeers(subjectAccountId, projectPeerId, groupPeerId);

        // AC-01, AC-02, AC-05: first device brings account ONLINE and broadcasts once
        chatPresenceService.handleSessionConnected(subjectAccountId, "ws-laptop");
        chatPresenceService.handleSessionConnected(subjectAccountId, "ws-mobile");

        List<ChatAccountPresenceResponse> onlineView =
                chatPresenceService.getVisiblePresence(projectPeerId, List.of(subjectAccountId));
        assertThat(onlineView).hasSize(1);
        assertThat(onlineView.getFirst().status()).isEqualTo(ChatPresenceStatus.ONLINE);
        assertThat(onlineView.getFirst().lastSeenAt()).isNull();

        verify(realtimePublisher, times(1)).publishToUser(eq(projectPeerId), any(ChatEventPayload.class));
        verify(realtimePublisher, times(1)).publishToUser(eq(groupPeerId), any(ChatEventPayload.class));

        // AC-06: disconnecting one device does NOT mark account Offline
        chatPresenceService.handleSessionDisconnected(subjectAccountId, "ws-laptop");
        List<ChatAccountPresenceResponse> stillOnlineView =
                chatPresenceService.getVisiblePresence(groupPeerId, List.of(subjectAccountId));
        assertThat(stillOnlineView.getFirst().status()).isEqualTo(ChatPresenceStatus.ONLINE);
        verify(realtimePublisher, times(1)).publishToUser(eq(projectPeerId), any(ChatEventPayload.class));

        // AC-03, AC-04: disconnecting last device marks Offline and persists Last Seen
        chatPresenceService.handleSessionDisconnected(subjectAccountId, "ws-mobile");

        ArgumentCaptor<ChatAccountPresenceDocument> savedCaptor =
                ArgumentCaptor.forClass(ChatAccountPresenceDocument.class);
        verify(accountPresenceRepository).save(savedCaptor.capture());
        Instant recordedLastSeen = savedCaptor.getValue().getLastSeenAt();
        assertThat(recordedLastSeen).isNotNull();

        when(accountPresenceRepository.findAllByAccountIdIn(List.of(subjectAccountId)))
                .thenReturn(List.of(savedCaptor.getValue()));

        List<ChatAccountPresenceResponse> offlineView =
                chatPresenceService.getVisiblePresence(projectPeerId, List.of(subjectAccountId));
        assertThat(offlineView.getFirst().status()).isEqualTo(ChatPresenceStatus.OFFLINE);
        assertThat(offlineView.getFirst().lastSeenAt()).isEqualTo(recordedLastSeen);
    }

    @Test
    void visibilityIncludesDmPeersButExcludesStrangersAndRemovedGroupMembersAndStripsCredentials() {
        configureSharedProjectGroupAndDmPeers(subjectAccountId, projectPeerId, groupPeerId, dmPeerId);

        when(chatRoomMemberRepository.findByAccountIdAndStatus(strangerAccountId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of());
        when(projectMembershipQueryService.findActiveProjectIdsByAccountId(strangerAccountId))
                .thenReturn(Set.of());

        chatPresenceService.handleSessionConnected(subjectAccountId, "ws-session-1");

        // DM peer CAN view Presence status
        List<ChatAccountPresenceResponse> dmPeerResult =
                chatPresenceService.getVisiblePresence(dmPeerId, List.of(subjectAccountId));
        assertThat(dmPeerResult).hasSize(1);
        assertThat(dmPeerResult.getFirst().status()).isEqualTo(ChatPresenceStatus.ONLINE);

        // AC-09: unrelated stranger sees nothing
        List<ChatAccountPresenceResponse> strangerResult =
                chatPresenceService.getVisiblePresence(strangerAccountId, List.of(subjectAccountId));
        assertThat(strangerResult).isEmpty();

        // AC-10: stranger and removed group member never receive PRESENCE_UPDATED events
        verify(realtimePublisher, never()).publishToUser(eq(strangerAccountId), any(ChatEventPayload.class));
        verify(realtimePublisher, never()).publishToUser(eq(removedGroupPeerId), any(ChatEventPayload.class));
        verify(realtimePublisher, times(1)).publishToUser(eq(dmPeerId), any(ChatEventPayload.class));

        // AC-11: Presence event payload contains only accountId, status, lastSeenAt (no credentials)
        ArgumentCaptor<ChatEventPayload> eventCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToUser(eq(groupPeerId), eventCaptor.capture());
        ChatEventPayload emittedEvent = eventCaptor.getValue();
        assertThat(emittedEvent.eventType()).isEqualTo(ChatEventType.PRESENCE_UPDATED);
        assertThat(emittedEvent.data()).isInstanceOf(ChatPresenceEventData.class);
        ChatPresenceEventData presenceData = (ChatPresenceEventData) emittedEvent.data();
        assertThat(presenceData.accountId()).isEqualTo(subjectAccountId);
        assertThat(presenceData.status()).isEqualTo(ChatPresenceStatus.ONLINE);
        assertThat(presenceData.lastSeenAt()).isNull();
    }

    @Test
    void hiddenPresenceRespectsConfigurableHiddenDisplayModeAndHidesLastSeen() {
        configureSharedProjectAndGroupPeers(subjectAccountId, projectPeerId, groupPeerId);

        ChatAccountPresenceDocument storedPresence = new ChatAccountPresenceDocument();
        storedPresence.setAccountId(subjectAccountId);
        storedPresence.setHidden(false);
        storedPresence.setLastSeenAt(Instant.parse("2026-12-11T08:00:00Z"));
        when(accountPresenceRepository.findById(subjectAccountId)).thenReturn(Optional.of(storedPresence));

        chatPresenceService.handleSessionConnected(subjectAccountId, "ws-device-1");

        // AC-12 (mode = UNAVAILABLE default): enabling hidden masks Online & Last Seen
        presenceProperties.setHiddenDisplayMode(ChatPresenceHiddenDisplayMode.UNAVAILABLE);
        ChatMyPresenceSettingsResponse settings =
                chatPresenceService.updateMyPresenceSettings(subjectAccountId, true);
        assertThat(settings.hidden()).isTrue();
        assertThat(settings.activeSessionCount()).isEqualTo(1);

        when(accountPresenceRepository.findAllByAccountIdIn(List.of(subjectAccountId)))
                .thenReturn(List.of(storedPresence));

        List<ChatAccountPresenceResponse> hiddenAsUnavailable =
                chatPresenceService.getVisiblePresence(projectPeerId, List.of(subjectAccountId));
        assertThat(hiddenAsUnavailable.getFirst().status()).isEqualTo(ChatPresenceStatus.UNAVAILABLE);
        assertThat(hiddenAsUnavailable.getFirst().lastSeenAt()).isNull();

        // AC-12 (mode = OFFLINE): configurable alternative display state
        presenceProperties.setHiddenDisplayMode(ChatPresenceHiddenDisplayMode.OFFLINE);
        List<ChatAccountPresenceResponse> hiddenAsOffline =
                chatPresenceService.getVisiblePresence(projectPeerId, List.of(subjectAccountId));
        assertThat(hiddenAsOffline.getFirst().status()).isEqualTo(ChatPresenceStatus.OFFLINE);
        assertThat(hiddenAsOffline.getFirst().lastSeenAt()).isNull();
    }

    @Test
    void lastSeenPolicyDisabledSuppressesLastSeenTimestamp() {
        configureSharedProjectAndGroupPeers(subjectAccountId, projectPeerId, groupPeerId);

        ChatAccountPresenceDocument offlineDoc = new ChatAccountPresenceDocument();
        offlineDoc.setAccountId(subjectAccountId);
        offlineDoc.setHidden(false);
        offlineDoc.setLastSeenAt(Instant.parse("2026-12-11T07:30:00Z"));
        when(accountPresenceRepository.findAllByAccountIdIn(List.of(subjectAccountId)))
                .thenReturn(List.of(offlineDoc));

        presenceProperties.setLastSeenPolicy(ChatPresenceLastSeenPolicy.DISABLED);
        List<ChatAccountPresenceResponse> result =
                chatPresenceService.getVisiblePresence(projectPeerId, List.of(subjectAccountId));

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().status()).isEqualTo(ChatPresenceStatus.OFFLINE);
        assertThat(result.getFirst().lastSeenAt()).isNull();
    }

    @Test
    void inMemoryStoreExpiresSessionAfterTtlAndSweepMarksAccountOffline() {
        InMemoryChatPresenceSessionStore ttlStore = new InMemoryChatPresenceSessionStore();
        Instant t0 = Instant.parse("2026-12-11T09:00:00Z");
        Duration ttl = Duration.ofSeconds(45);

        ttlStore.recordHeartbeat(subjectAccountId, "ws-tab-1", t0, ttl);
        assertThat(ttlStore.countActiveSessions(subjectAccountId, t0.plusSeconds(30))).isEqualTo(1);

        // Heartbeat extends TTL beyond original expiration
        ttlStore.recordHeartbeat(subjectAccountId, "ws-tab-1", t0.plusSeconds(30), ttl);
        assertThat(ttlStore.countActiveSessions(subjectAccountId, t0.plusSeconds(60))).isEqualTo(1);

        // AC-07: unexpected connection loss expires after TTL without further heartbeats
        Set<UUID> expiredAccounts = ttlStore.sweepExpiredAccounts(t0.plusSeconds(80));
        assertThat(expiredAccounts).containsExactly(subjectAccountId);
        assertThat(ttlStore.countActiveSessions(subjectAccountId, t0.plusSeconds(80))).isZero();
    }

    @Test
    @SuppressWarnings("unchecked")
    void scheduledSweepMarksExpiredAccountOfflineAndBroadcastsEvent() {
        ChatPresenceSessionStore mockedStore = mock(ChatPresenceSessionStore.class);
        ObjectProvider<ChatRealtimePublisher> publisherProvider = mock(ObjectProvider.class);
        when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);

        ChatPresenceServiceImpl serviceWithMockedStore = new ChatPresenceServiceImpl(
                mockedStore,
                accountPresenceRepository,
                chatRoomMemberRepository,
                chatRoomRepository,
                projectMembershipQueryService,
                chatAccessPolicy,
                presenceProperties,
                publisherProvider);

        configureSharedProjectAndGroupPeers(subjectAccountId, projectPeerId, groupPeerId);
        when(mockedStore.sweepExpiredAccounts(any())).thenReturn(Set.of(subjectAccountId));

        serviceWithMockedStore.sweepExpiredSessions();

        verify(accountPresenceRepository).save(any(ChatAccountPresenceDocument.class));
        ArgumentCaptor<ChatEventPayload> eventCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToUser(eq(projectPeerId), eventCaptor.capture());
        ChatPresenceEventData eventData = (ChatPresenceEventData) eventCaptor.getValue().data();
        assertThat(eventData.status()).isEqualTo(ChatPresenceStatus.OFFLINE);
        assertThat(eventData.lastSeenAt()).isNotNull();
    }

    private void configureSharedProjectAndGroupPeers(UUID targetId, UUID sharedProjectPeer, UUID sharedGroupPeer) {
        configureSharedProjectGroupAndDmPeers(targetId, sharedProjectPeer, sharedGroupPeer, null);
    }

    private void configureSharedProjectGroupAndDmPeers(
            UUID targetId, UUID sharedProjectPeer, UUID sharedGroupPeer, UUID sharedDmPeer) {
        UUID projectId = UUID.randomUUID();
        UUID groupRoomId = UUID.randomUUID();
        UUID dmRoomId = UUID.randomUUID();

        when(projectMembershipQueryService.findActiveProjectIdsByAccountId(targetId))
                .thenReturn(Set.of(projectId));
        when(projectMembershipQueryService.findActiveMemberAccountIdsInProjects(Set.of(projectId)))
                .thenReturn(Set.of(targetId, sharedProjectPeer));

        when(projectMembershipQueryService.findActiveProjectIdsByAccountId(sharedProjectPeer))
                .thenReturn(Set.of(projectId));
        when(projectMembershipQueryService.findActiveProjectIdsByAccountId(sharedGroupPeer))
                .thenReturn(Set.of());
        if (sharedDmPeer != null) {
            when(projectMembershipQueryService.findActiveProjectIdsByAccountId(sharedDmPeer))
                    .thenReturn(Set.of());
        }

        ChatRoomMemberDocument targetGroupMembership = new ChatRoomMemberDocument();
        targetGroupMembership.setRoomId(groupRoomId);
        targetGroupMembership.setAccountId(targetId);
        targetGroupMembership.setStatus(ChatMemberStatus.ACTIVE);

        ChatRoomMemberDocument targetDmMembership = new ChatRoomMemberDocument();
        targetDmMembership.setRoomId(dmRoomId);
        targetDmMembership.setAccountId(targetId);
        targetDmMembership.setStatus(ChatMemberStatus.ACTIVE);

        when(chatRoomMemberRepository.findByAccountIdAndStatus(targetId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(targetGroupMembership, targetDmMembership));

        ChatRoomMemberDocument peerGroupMembership = new ChatRoomMemberDocument();
        peerGroupMembership.setRoomId(groupRoomId);
        peerGroupMembership.setAccountId(sharedGroupPeer);
        peerGroupMembership.setStatus(ChatMemberStatus.ACTIVE);

        when(chatRoomMemberRepository.findByAccountIdAndStatus(sharedGroupPeer, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(peerGroupMembership));
        when(chatRoomMemberRepository.findByAccountIdAndStatus(sharedProjectPeer, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of());

        ChatRoomDocument groupRoom = new ChatRoomDocument();
        groupRoom.setId(groupRoomId);
        groupRoom.setRoomType(ChatRoomType.GROUP);

        ChatRoomDocument dmRoom = new ChatRoomDocument();
        dmRoom.setId(dmRoomId);
        dmRoom.setRoomType(ChatRoomType.DM);

        if (sharedDmPeer != null) {
            ChatRoomMemberDocument peerDmMembership = new ChatRoomMemberDocument();
            peerDmMembership.setRoomId(dmRoomId);
            peerDmMembership.setAccountId(sharedDmPeer);
            peerDmMembership.setStatus(ChatMemberStatus.ACTIVE);

            when(chatRoomMemberRepository.findByAccountIdAndStatus(sharedDmPeer, ChatMemberStatus.ACTIVE))
                    .thenReturn(List.of(peerDmMembership));
            when(chatRoomRepository.findByIdInAndRoomTypeIn(
                            Set.of(groupRoomId, dmRoomId), List.of(ChatRoomType.GROUP, ChatRoomType.DM)))
                    .thenReturn(List.of(groupRoom, dmRoom));
            when(chatRoomRepository.findByIdInAndRoomTypeIn(
                            Set.of(dmRoomId), List.of(ChatRoomType.GROUP, ChatRoomType.DM)))
                    .thenReturn(List.of(dmRoom));
            when(chatRoomMemberRepository.findByRoomIdInAndStatus(
                            Set.of(groupRoomId, dmRoomId), ChatMemberStatus.ACTIVE))
                    .thenReturn(List.of(targetGroupMembership, peerGroupMembership, targetDmMembership, peerDmMembership));
            when(chatRoomMemberRepository.findByRoomIdInAndStatus(Set.of(dmRoomId), ChatMemberStatus.ACTIVE))
                    .thenReturn(List.of(targetDmMembership, peerDmMembership));
        } else {
            when(chatRoomRepository.findByIdInAndRoomTypeIn(
                            Set.of(groupRoomId, dmRoomId), List.of(ChatRoomType.GROUP, ChatRoomType.DM)))
                    .thenReturn(List.of(groupRoom));
            when(chatRoomMemberRepository.findByRoomIdInAndStatus(Set.of(groupRoomId), ChatMemberStatus.ACTIVE))
                    .thenReturn(List.of(targetGroupMembership, peerGroupMembership));
        }
        when(chatRoomRepository.findByIdInAndRoomTypeIn(
                        Set.of(groupRoomId), List.of(ChatRoomType.GROUP, ChatRoomType.DM)))
                .thenReturn(List.of(groupRoom));
        when(chatRoomMemberRepository.findByRoomIdInAndStatus(Set.of(groupRoomId), ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(targetGroupMembership, peerGroupMembership));
    }
}
