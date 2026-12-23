package com.go.go.chat.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.contract.ChatNotificationRequestedEvent;
import com.go.go.chat.contract.ChatRoomSummaryResponse;
import com.go.go.chat.dto.ChatGroupDetailResponse;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.service.ChatGroupServiceImpl;
import com.go.go.common.authorization.ProjectAccessService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.messaging.simp.SimpMessagingTemplate;

class ChatWebSocketPhase2Test {

    @Test
    void publisher_broadcastsFiveRoomEventsToRoomTopic_andBlocksRoomMuteBroadcast() {
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        ChatMetrics chatMetrics = mock(ChatMetrics.class);
        ChatRealtimePublisherImpl publisher = ChatRealtimePublisherImpl.forTesting(messagingTemplate, chatMetrics);

        UUID roomId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();

        List<ChatEventType> roomEvents = List.of(
                ChatEventType.MESSAGE_PINNED,
                ChatEventType.MESSAGE_UNPINNED,
                ChatEventType.POST_PINNED,
                ChatEventType.POST_UNPINNED,
                ChatEventType.CHANNEL_READ_STATE_UPDATED);

        for (ChatEventType eventType : roomEvents) {
            ChatEventPayload payload = new ChatEventPayload(eventType, roomId, projectId, now, Map.of("ok", true));
            publisher.publishToRoom(roomId, projectId, payload);
            verify(messagingTemplate).convertAndSend("/topic/projects." + projectId + ".rooms." + roomId, payload);
        }

        ChatEventPayload muteEvent = new ChatEventPayload(
                ChatEventType.ROOM_MUTE_UPDATED, roomId, projectId, now, Map.of("muted", true));
        publisher.publishToRoom(roomId, projectId, muteEvent);
        verify(messagingTemplate, never()).convertAndSend(any(String.class), eq(muteEvent));

        publisher.publishToUser(userId, muteEvent);
        verify(messagingTemplate).convertAndSendToUser(userId.toString(), "/queue/chat.notifications", muteEvent);
    }

    @Test
    void groupService_mapsMutedFlagOnListAndDetail() {
        ChatRoomRepository roomRepository = mock(ChatRoomRepository.class);
        ChatRoomMemberRepository memberRepository = mock(ChatRoomMemberRepository.class);
        ChatAccessPolicy accessPolicy = mock(ChatAccessPolicy.class);
        ProjectAccessService projectAccessService = mock(ProjectAccessService.class);
        AccountQueryService accountQueryService = mock(AccountQueryService.class);
        ChatRealtimePublisher realtimePublisher = mock(ChatRealtimePublisher.class);
        ChatSessionRegistry sessionRegistry = mock(ChatSessionRegistry.class);
        ChatMetrics chatMetrics = mock(ChatMetrics.class);
        ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);

        ChatGroupServiceImpl groupService = new ChatGroupServiceImpl(
                roomRepository,
                memberRepository,
                accessPolicy,
                projectAccessService,
                accountQueryService,
                realtimePublisher,
                sessionRegistry,
                chatMetrics,
                null,
                eventPublisher);

        UUID roomId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setRoomType(ChatRoomType.GROUP);
        room.setStatus(ChatRoomStatus.ACTIVE);
        room.setName("Backend Squad");
        room.setLastSeq(10L);
        room.setUpdatedAt(Instant.now());

        ChatRoomMemberDocument mutedSelf = new ChatRoomMemberDocument();
        mutedSelf.setId(UUID.randomUUID());
        mutedSelf.setRoomId(roomId);
        mutedSelf.setAccountId(actorId);
        mutedSelf.setRoomRole(ChatRoomRole.MEMBER);
        mutedSelf.setStatus(ChatMemberStatus.ACTIVE);
        mutedSelf.setLastReadSeq(7L);
        mutedSelf.setMuted(true);

        when(accountQueryService.findEnabledAccount(actorId))
                .thenReturn(Optional.of(new AccountSummary(actorId, "Luan", "luan@go.local", null, true)));
        when(memberRepository.findByAccountIdAndStatus(actorId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(mutedSelf));
        when(roomRepository.findByIdInAndProjectIdIsNullAndRoomTypeAndArchivedAtIsNullOrderByUpdatedAtDesc(
                Set.of(roomId), ChatRoomType.GROUP))
                .thenReturn(List.of(room));

        ChatRoomPageResponse<ChatRoomSummaryResponse> page = groupService.listMyGroups(null, false, 0, 20, actorId);
        assertThat(page.items()).hasSize(1);
        assertThat(page.items().getFirst().muted()).isTrue();
        assertThat(page.items().getFirst().unreadCount()).isEqualTo(3L);

        when(roomRepository.findByIdAndProjectIdIsNullAndRoomType(roomId, ChatRoomType.GROUP))
                .thenReturn(Optional.of(room));
        when(memberRepository.findByRoomIdAndAccountId(roomId, actorId))
                .thenReturn(Optional.of(mutedSelf));
        when(accessPolicy.requireRoomReadAccess(roomId, actorId))
                .thenReturn(new AuthorizedRoomContext(room, mutedSelf, null));
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(roomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(mutedSelf));
        when(accountQueryService.findAccountSummariesByIds(List.of(actorId)))
                .thenReturn(Map.of(actorId, new AccountSummary(actorId, "Luan", "luan@go.local", null, true)));

        ChatGroupDetailResponse detail = groupService.getGroupDetail(null, roomId, actorId);
        assertThat(detail.muted()).isTrue();
    }

    @Test
    void groupService_joinRequestPublishesNotificationOnlyToUnmutedOtherAdmins() {
        ChatRoomRepository roomRepository = mock(ChatRoomRepository.class);
        ChatRoomMemberRepository memberRepository = mock(ChatRoomMemberRepository.class);
        ChatAccessPolicy accessPolicy = mock(ChatAccessPolicy.class);
        ProjectAccessService projectAccessService = mock(ProjectAccessService.class);
        AccountQueryService accountQueryService = mock(AccountQueryService.class);
        ChatRealtimePublisher realtimePublisher = mock(ChatRealtimePublisher.class);
        ChatSessionRegistry sessionRegistry = mock(ChatSessionRegistry.class);
        ChatMetrics chatMetrics = mock(ChatMetrics.class);
        ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);

        ChatGroupServiceImpl groupService = new ChatGroupServiceImpl(
                roomRepository,
                memberRepository,
                accessPolicy,
                projectAccessService,
                accountQueryService,
                realtimePublisher,
                sessionRegistry,
                chatMetrics,
                null,
                eventPublisher);

        UUID roomId = UUID.randomUUID();
        UUID requesterId = UUID.randomUUID();
        UUID unmutedAdminId = UUID.randomUUID();
        UUID mutedAdminId = UUID.randomUUID();

        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setRoomType(ChatRoomType.GROUP);
        room.setStatus(ChatRoomStatus.ACTIVE);
        room.setName("Approval Group");
        room.setRequireApproval(true);

        ChatRoomMemberDocument unmutedAdmin = new ChatRoomMemberDocument();
        unmutedAdmin.setId(UUID.randomUUID());
        unmutedAdmin.setRoomId(roomId);
        unmutedAdmin.setAccountId(unmutedAdminId);
        unmutedAdmin.setRoomRole(ChatRoomRole.ADMIN);
        unmutedAdmin.setStatus(ChatMemberStatus.ACTIVE);
        unmutedAdmin.setMuted(false);

        ChatRoomMemberDocument mutedAdmin = new ChatRoomMemberDocument();
        mutedAdmin.setId(UUID.randomUUID());
        mutedAdmin.setRoomId(roomId);
        mutedAdmin.setAccountId(mutedAdminId);
        mutedAdmin.setRoomRole(ChatRoomRole.ADMIN);
        mutedAdmin.setStatus(ChatMemberStatus.ACTIVE);
        mutedAdmin.setMuted(true);

        when(accountQueryService.findEnabledAccount(requesterId))
                .thenReturn(Optional.of(new AccountSummary(requesterId, "New User", "new@go.local", null, true)));
        when(roomRepository.findByIdAndProjectIdIsNullAndRoomType(roomId, ChatRoomType.GROUP))
                .thenReturn(Optional.of(room));
        when(memberRepository.findByRoomIdAndAccountId(roomId, requesterId)).thenReturn(Optional.empty());
        when(memberRepository.save(any(ChatRoomMemberDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(memberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(roomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(unmutedAdmin, mutedAdmin));
        when(accountQueryService.findAccountSummariesByIds(List.of(requesterId)))
                .thenReturn(Map.of(requesterId, new AccountSummary(requesterId, "New User", "new@go.local", null, true)));

        groupService.joinGroupByLink(null, roomId, requesterId);

        // Both admins still receive WS MEMBER_JOIN_REQUESTED
        verify(realtimePublisher).publishToUser(eq(unmutedAdminId), any(ChatEventPayload.class));
        verify(realtimePublisher).publishToUser(eq(mutedAdminId), any(ChatEventPayload.class));

        // Only unmuted admin receives In-App Notification bell event
        ArgumentCaptor<ChatNotificationRequestedEvent> eventCaptor =
                ArgumentCaptor.forClass(ChatNotificationRequestedEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        ChatNotificationRequestedEvent notif = eventCaptor.getValue();
        assertThat(notif.eventType()).isEqualTo("CHAT_JOIN_REQUESTED");
        assertThat(notif.targetType()).isEqualTo("CHAT_ROOM");
        assertThat(notif.roomType()).isEqualTo("GROUP");
        assertThat(notif.roomName()).isEqualTo("Approval Group");
        assertThat(notif.recipientAccountIds()).containsExactly(unmutedAdminId);
    }
}
