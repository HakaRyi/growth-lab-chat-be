package com.go.go.chat.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountDisabledEvent;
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
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

class ChatCoreEventListenerTest {

    private ChatRoomMemberRepository memberRepository;
    private ChatRoomRepository roomRepository;
    private ChatSessionRegistry sessionRegistry;
    private ChatRealtimePublisher realtimePublisher;
    private ApplicationEventPublisher applicationEventPublisher;
    private ChatCoreEventListener listener;

    private final UUID projectId = UUID.randomUUID();
    private final UUID accountId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        memberRepository = mock(ChatRoomMemberRepository.class);
        roomRepository = mock(ChatRoomRepository.class);
        sessionRegistry = mock(ChatSessionRegistry.class);
        realtimePublisher = mock(ChatRealtimePublisher.class);
        applicationEventPublisher = mock(ApplicationEventPublisher.class);
        listener = new ChatCoreEventListener(
                memberRepository, roomRepository, sessionRegistry, realtimePublisher, applicationEventPublisher);
    }

    @Test
    void onProjectCreatedProvisionsDefaultGroupInPendingActivationWithOwnerAsAdmin() {
        when(roomRepository.findByProjectIdAndRoomTypeAndIsDefaultTrue(projectId, ChatRoomType.GROUP))
                .thenReturn(Optional.empty());

        listener.onProjectCreated(new ProjectCreatedEvent(projectId, actorId, "Growth Lab", Instant.now()));

        ArgumentCaptor<ChatRoomDocument> roomCaptor = ArgumentCaptor.forClass(ChatRoomDocument.class);
        verify(roomRepository).save(roomCaptor.capture());
        ChatRoomDocument savedRoom = roomCaptor.getValue();
        assertThat(savedRoom.isDefault()).isTrue();
        assertThat(savedRoom.getStatus()).isEqualTo(ChatRoomStatus.PENDING_ACTIVATION);
        assertThat(savedRoom.getRoomType()).isEqualTo(ChatRoomType.GROUP);

        ArgumentCaptor<ChatRoomMemberDocument> memberCaptor = ArgumentCaptor.forClass(ChatRoomMemberDocument.class);
        verify(memberRepository).save(memberCaptor.capture());
        assertThat(memberCaptor.getValue().getAccountId()).isEqualTo(actorId);
        assertThat(memberCaptor.getValue().getRoomRole()).isEqualTo(ChatRoomRole.ADMIN);
        assertThat(memberCaptor.getValue().getStatus()).isEqualTo(ChatMemberStatus.ACTIVE);
    }

    @Test
    void onProjectMemberAddedSyncsDefaultGroupAndActivatesAtThreeMembers() {
        UUID defaultGroupId = UUID.randomUUID();
        ChatRoomDocument defaultGroup = new ChatRoomDocument();
        defaultGroup.setId(defaultGroupId);
        defaultGroup.setProjectId(projectId);
        defaultGroup.setRoomType(ChatRoomType.GROUP);
        defaultGroup.setDefault(true);
        defaultGroup.setStatus(ChatRoomStatus.PENDING_ACTIVATION);

        when(roomRepository.findByProjectIdAndRoomTypeAndIsDefaultTrue(projectId, ChatRoomType.GROUP))
                .thenReturn(Optional.of(defaultGroup));
        when(memberRepository.findByRoomIdAndAccountId(defaultGroupId, accountId)).thenReturn(Optional.empty());
        when(memberRepository.countByRoomIdAndStatus(defaultGroupId, ChatMemberStatus.ACTIVE)).thenReturn(3L);

        listener.onProjectMemberAdded(new ProjectMemberAddedEvent(projectId, accountId, actorId, Instant.now()));

        assertThat(defaultGroup.getStatus()).isEqualTo(ChatRoomStatus.ACTIVE);
        verify(roomRepository).save(defaultGroup);
        verify(memberRepository).save(any(ChatRoomMemberDocument.class));
        verify(realtimePublisher).publishToRoom(eq(defaultGroupId), eq(projectId), any(ChatEventPayload.class));
    }

    @Test
    void onProjectMembershipRevokedSuspendsDefaultGroupWhenDroppingBelowThree() {
        UUID defaultGroupId = UUID.randomUUID();
        ChatRoomMemberDocument removed = new ChatRoomMemberDocument();
        removed.setId(UUID.randomUUID());
        removed.setRoomId(defaultGroupId);
        removed.setProjectId(projectId);
        removed.setAccountId(accountId);
        removed.setRoomRole(ChatRoomRole.MEMBER);
        removed.setStatus(ChatMemberStatus.ACTIVE);

        ChatRoomDocument defaultGroup = new ChatRoomDocument();
        defaultGroup.setId(defaultGroupId);
        defaultGroup.setRoomType(ChatRoomType.GROUP);
        defaultGroup.setProjectId(projectId);
        defaultGroup.setDefault(true);
        defaultGroup.setStatus(ChatRoomStatus.ACTIVE);

        ChatRoomMemberDocument remainingOne = new ChatRoomMemberDocument();
        remainingOne.setAccountId(actorId);
        remainingOne.setRoomRole(ChatRoomRole.ADMIN);

        when(memberRepository.findByAccountIdAndStatusInAndProjectId(
                eq(accountId), any(), eq(projectId))).thenReturn(List.of(removed));
        when(roomRepository.findById(defaultGroupId)).thenReturn(Optional.of(defaultGroup));
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(defaultGroupId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(remainingOne));

        listener.onProjectMembershipRevoked(
                new ProjectMembershipRevokedEvent(projectId, accountId, actorId, Instant.now()));

        assertThat(defaultGroup.getStatus()).isEqualTo(ChatRoomStatus.SUSPENDED_MIN_MEMBERS);
        assertThat(defaultGroup.isArchived()).isFalse();
        verify(roomRepository).save(defaultGroup);
        verify(sessionRegistry).revokeRoomAccess(accountId, defaultGroupId, projectId, "PROJECT_MEMBERSHIP_REVOKED");
    }

    @Test
    void onProjectMembershipRevokedPromotesSoleAdminInRegularGroupAndRevokesWs() {
        UUID groupId = UUID.randomUUID();
        UUID successorId = UUID.randomUUID();

        ChatRoomMemberDocument adminMember = new ChatRoomMemberDocument();
        adminMember.setId(UUID.randomUUID());
        adminMember.setRoomId(groupId);
        adminMember.setProjectId(projectId);
        adminMember.setAccountId(accountId);
        adminMember.setRoomRole(ChatRoomRole.ADMIN);
        adminMember.setStatus(ChatMemberStatus.ACTIVE);

        ChatRoomMemberDocument s1 = new ChatRoomMemberDocument();
        s1.setAccountId(successorId);
        s1.setRoomRole(ChatRoomRole.MEMBER);
        ChatRoomMemberDocument s2 = new ChatRoomMemberDocument();
        s2.setAccountId(UUID.randomUUID());
        s2.setRoomRole(ChatRoomRole.MEMBER);
        ChatRoomMemberDocument s3 = new ChatRoomMemberDocument();
        s3.setAccountId(UUID.randomUUID());
        s3.setRoomRole(ChatRoomRole.MEMBER);

        ChatRoomDocument group = new ChatRoomDocument();
        group.setId(groupId);
        group.setRoomType(ChatRoomType.GROUP);
        group.setProjectId(projectId);
        group.setStatus(ChatRoomStatus.ACTIVE);

        when(memberRepository.findByAccountIdAndStatusInAndProjectId(
                eq(accountId), any(), eq(projectId))).thenReturn(List.of(adminMember));
        when(roomRepository.findById(groupId)).thenReturn(Optional.of(group));
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(groupId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(s1, s2, s3));

        listener.onProjectMembershipRevoked(
                new ProjectMembershipRevokedEvent(projectId, accountId, actorId, Instant.now()));

        assertThat(adminMember.getStatus()).isEqualTo(ChatMemberStatus.REMOVED);
        assertThat(s1.getRoomRole()).isEqualTo(ChatRoomRole.ADMIN);
        assertThat(group.isArchived()).isFalse();
        verify(sessionRegistry).revokeRoomAccess(accountId, groupId, projectId, "PROJECT_MEMBERSHIP_REVOKED");

        ArgumentCaptor<ChatEventPayload> events = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher, org.mockito.Mockito.times(2))
                .publishToRoom(eq(groupId), eq(projectId), events.capture());
        assertThat(events.getAllValues())
                .extracting(ChatEventPayload::eventType)
                .containsExactlyInAnyOrder(ChatEventType.GROUP_ADMIN_TRANSFERRED, ChatEventType.MEMBER_REMOVED);
    }

    @Test
    void onAccountDisabledRevokesAllSessions() {
        listener.onAccountDisabled(new AccountDisabledEvent(accountId, actorId, Instant.now()));
        verify(sessionRegistry).revokeAllSessions(accountId, "ACCOUNT_DISABLED");
    }

    @Test
    void onProjectArchivedArchivesOpenRoomsAndPublishesChannelArchived() {
        UUID channelId = UUID.randomUUID();
        UUID groupId = UUID.randomUUID();
        ChatRoomDocument channel = new ChatRoomDocument();
        channel.setId(channelId);
        channel.setRoomType(ChatRoomType.CHANNEL);
        channel.setProjectId(projectId);

        ChatRoomDocument group = new ChatRoomDocument();
        group.setId(groupId);
        group.setRoomType(ChatRoomType.GROUP);
        group.setProjectId(projectId);

        when(roomRepository.findByProjectIdAndArchivedAtIsNull(projectId)).thenReturn(List.of(channel, group));

        listener.onProjectArchived(new ProjectArchivedEvent(projectId, actorId, Instant.now()));

        assertThat(channel.getStatus()).isEqualTo(ChatRoomStatus.ARCHIVED);
        assertThat(channel.isArchived()).isTrue();
        assertThat(group.getStatus()).isEqualTo(ChatRoomStatus.ARCHIVED);
        verify(roomRepository).save(channel);
        verify(roomRepository).save(group);
        verify(realtimePublisher).publishToRoom(eq(channelId), eq(projectId), any(ChatEventPayload.class));
    }

    @Test
    void onProjectMembershipRevokedSkipsChannelRoomsManagedByChannelListener() {
        UUID channelId = UUID.randomUUID();
        ChatRoomMemberDocument channelMembership = new ChatRoomMemberDocument();
        channelMembership.setId(UUID.randomUUID());
        channelMembership.setRoomId(channelId);
        channelMembership.setProjectId(projectId);
        channelMembership.setAccountId(accountId);
        channelMembership.setRoomRole(ChatRoomRole.MEMBER);
        channelMembership.setStatus(ChatMemberStatus.ACTIVE);

        ChatRoomDocument channel = new ChatRoomDocument();
        channel.setId(channelId);
        channel.setRoomType(ChatRoomType.CHANNEL);
        channel.setProjectId(projectId);

        when(memberRepository.findByAccountIdAndStatusInAndProjectId(
                eq(accountId), any(), eq(projectId))).thenReturn(List.of(channelMembership));
        when(roomRepository.findById(channelId)).thenReturn(Optional.of(channel));

        listener.onProjectMembershipRevoked(
                new ProjectMembershipRevokedEvent(projectId, accountId, actorId, Instant.now()));

        assertThat(channelMembership.getStatus()).isEqualTo(ChatMemberStatus.ACTIVE);
        verifyNoInteractions(realtimePublisher, sessionRegistry);
    }
}
