package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.dto.ChatReadStateResponse;
import com.go.go.chat.dto.ChatReadStateUpdateRequest;
import com.go.go.chat.dto.ChatRoomMuteResponse;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

@ExtendWith(MockitoExtension.class)
class ChatRoomMuteAndReadStateTest {

    @Mock
    private ChatAccessPolicy chatAccessPolicy;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Mock
    private ChatRoomSequenceRepository chatRoomSequenceRepository;

    @Mock
    private ChatRealtimePublisher realtimePublisher;

    @Mock
    private ChatMetrics chatMetrics;

    private ChatRoomMuteServiceImpl muteService;
    private ChatReadStateServiceImpl readStateService;
    private UUID roomId;
    private UUID projectId;
    private UUID callerAccountId;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<ChatRealtimePublisher> publisherProvider = org.mockito.Mockito.mock(ObjectProvider.class);
        lenient().when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);

        muteService = new ChatRoomMuteServiceImpl(
                chatAccessPolicy, chatRoomMemberRepository, publisherProvider, chatMetrics);
        readStateService = new ChatReadStateServiceImpl(
                chatAccessPolicy, chatRoomSequenceRepository, publisherProvider, chatMetrics);

        roomId = UUID.randomUUID();
        projectId = UUID.randomUUID();
        callerAccountId = UUID.randomUUID();
    }

    @Test
    void updateRoomMute_persistsMutedStateAndPushesOnlyToUserQueue() {
        ChatRoomDocument chatRoom = new ChatRoomDocument();
        chatRoom.setId(roomId);
        chatRoom.setProjectId(projectId);
        chatRoom.setRoomType(ChatRoomType.GROUP);

        ChatRoomMemberDocument membership = new ChatRoomMemberDocument();
        membership.setRoomId(roomId);
        membership.setAccountId(callerAccountId);
        membership.setRoomRole(ChatRoomRole.MEMBER);
        membership.setStatus(ChatMemberStatus.ACTIVE);
        membership.setMuted(false);

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(chatRoom, membership, null));
        when(chatRoomMemberRepository.save(any(ChatRoomMemberDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ChatRoomMuteResponse muteResponse = muteService.updateRoomMute(roomId, callerAccountId, true);

        assertThat(muteResponse.roomId()).isEqualTo(roomId);
        assertThat(muteResponse.muted()).isTrue();
        assertThat(membership.isMuted()).isTrue();

        ArgumentCaptor<ChatEventPayload> eventCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToUser(eq(callerAccountId), eventCaptor.capture());
        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());
        assertThat(eventCaptor.getValue().eventType()).isEqualTo(ChatEventType.ROOM_MUTE_UPDATED);
    }

    @Test
    void updateReadState_supportsChannelAndPushesChannelReadStateUpdatedToUser() {
        ChatRoomDocument channelRoom = new ChatRoomDocument();
        channelRoom.setId(roomId);
        channelRoom.setProjectId(projectId);
        channelRoom.setRoomType(ChatRoomType.CHANNEL);
        channelRoom.setLastSeq(12L);

        ChatRoomMemberDocument membership = new ChatRoomMemberDocument();
        membership.setRoomId(roomId);
        membership.setAccountId(callerAccountId);
        membership.setRoomRole(ChatRoomRole.MEMBER);
        membership.setStatus(ChatMemberStatus.ACTIVE);
        membership.setLastReadSeq(5L);

        ChatRoomMemberDocument updatedMembership = new ChatRoomMemberDocument();
        updatedMembership.setRoomId(roomId);
        updatedMembership.setAccountId(callerAccountId);
        updatedMembership.setLastReadSeq(10L);

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId))
                .thenReturn(new AuthorizedRoomContext(channelRoom, membership, null));
        when(chatRoomSequenceRepository.advanceMemberLastReadSeq(roomId, callerAccountId, 10L))
                .thenReturn(Optional.of(updatedMembership));

        ChatReadStateResponse readStateResponse =
                readStateService.updateReadState(roomId, callerAccountId, new ChatReadStateUpdateRequest(10L));

        assertThat(readStateResponse.lastReadSeq()).isEqualTo(10L);
        assertThat(readStateResponse.roomLastSeq()).isEqualTo(12L);
        assertThat(readStateResponse.unreadCount()).isEqualTo(2L);

        ArgumentCaptor<ChatEventPayload> eventCaptor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToUser(eq(callerAccountId), eventCaptor.capture());
        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());
        assertThat(eventCaptor.getValue().eventType()).isEqualTo(ChatEventType.CHANNEL_READ_STATE_UPDATED);
    }
}
