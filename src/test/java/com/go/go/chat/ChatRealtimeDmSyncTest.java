package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.dto.ChatReadStateResponse;
import com.go.go.chat.dto.ChatReadStateUpdateRequest;
import com.go.go.chat.dto.SendChatMessageRequest;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatMessageValidator;
import com.go.go.chat.repository.ChatMessageReactionRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.service.ChatLastActivityService;
import com.go.go.chat.service.ChatMessageService;
import com.go.go.chat.service.ChatMessageServiceImpl;
import com.go.go.chat.service.ChatReadStateService;
import com.go.go.chat.service.ChatReadStateServiceImpl;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import java.util.List;
import java.util.Map;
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
class ChatRealtimeDmSyncTest {

    @Mock
    private ChatAccessPolicy chatAccessPolicy;

    @Mock
    private ChatMessageValidator chatMessageValidator;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private ChatMessageReactionRepository chatMessageReactionRepository;

    @Mock
    private ChatRoomSequenceRepository chatRoomSequenceRepository;

    @Mock
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Mock
    private AccountQueryService accountQueryService;

    @Mock
    private ChatRealtimePublisher realtimePublisher;

    @Mock
    private ChatMetrics chatMetrics;

    private ChatReadStateService readStateService;
    private ChatMessageService messageService;

    private UUID roomId;
    private UUID callerId;
    private UUID peerId;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<ChatRealtimePublisher> publisherProvider = mock(ObjectProvider.class);
        lenient().when(publisherProvider.getIfAvailable()).thenReturn(realtimePublisher);
        ObjectProvider<ChatRoomMemberRepository> memberRepoProvider = mock(ObjectProvider.class);
        lenient().when(memberRepoProvider.getIfAvailable()).thenReturn(chatRoomMemberRepository);

        readStateService = new ChatReadStateServiceImpl(
                chatAccessPolicy, chatRoomSequenceRepository, publisherProvider, chatMetrics);
        messageService = new ChatMessageServiceImpl(
                chatAccessPolicy,
                chatMessageValidator,
                chatMessageRepository,
                chatMessageReactionRepository,
                chatRoomSequenceRepository,
                new ChatLastActivityService(chatRoomSequenceRepository),
                accountQueryService,
                publisherProvider,
                chatMetrics,
                null,
                memberRepoProvider,
                null,
                null);

        roomId = UUID.randomUUID();
        callerId = UUID.randomUUID();
        peerId = UUID.randomUUID();
    }

    @Test
    void updateReadState_publishesReadStateUpdatedForDmWhenSeqAdvances() {
        ChatRoomDocument room = dmRoom(ChatRoomDocument.buildDirectKey(callerId, peerId), 10L);
        ChatRoomMemberDocument currentMember = member(callerId, 4L);
        ChatRoomMemberDocument updatedMember = member(callerId, 8L);

        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(room, currentMember, null));
        when(chatRoomSequenceRepository.advanceMemberLastReadSeq(roomId, callerId, 8L))
                .thenReturn(Optional.of(updatedMember));

        ChatReadStateResponse response = readStateService.updateReadState(
                roomId, callerId, new ChatReadStateUpdateRequest(8L));

        assertThat(response.lastReadSeq()).isEqualTo(8L);
        assertThat(response.unreadCount()).isEqualTo(2L);

        ArgumentCaptor<ChatEventPayload> captor = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToRoom(eq(roomId), eq(null), captor.capture());
        ChatEventPayload payload = captor.getValue();
        assertThat(payload.eventType()).isEqualTo(ChatEventType.READ_STATE_UPDATED);
        assertThat(payload.roomId()).isEqualTo(roomId);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) payload.data();
        assertThat(data).containsEntry("accountId", callerId).containsEntry("lastReadSeq", 8L);
    }

    @Test
    void updateReadState_skipsBroadcastWhenUnchangedOrSelfChat() {
        ChatRoomDocument dmRoom = dmRoom(ChatRoomDocument.buildDirectKey(callerId, peerId), 10L);
        ChatRoomMemberDocument currentMember = member(callerId, 8L);
        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(dmRoom, currentMember, null));
        when(chatRoomSequenceRepository.advanceMemberLastReadSeq(roomId, callerId, 8L))
                .thenReturn(Optional.of(currentMember));

        readStateService.updateReadState(roomId, callerId, new ChatReadStateUpdateRequest(8L));
        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());

        ChatRoomDocument selfRoom = dmRoom(ChatRoomDocument.buildDirectKey(callerId, callerId), 5L);
        ChatRoomMemberDocument selfBefore = member(callerId, 2L);
        ChatRoomMemberDocument selfAfter = member(callerId, 5L);
        when(chatAccessPolicy.requireRoomReadAccess(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(selfRoom, selfBefore, null));
        when(chatRoomSequenceRepository.advanceMemberLastReadSeq(roomId, callerId, 5L))
                .thenReturn(Optional.of(selfAfter));

        readStateService.updateReadState(roomId, callerId, new ChatReadStateUpdateRequest(5L));
        verify(realtimePublisher, never()).publishToRoom(any(), any(), any());
    }

    @Test
    void sendMessage_notifiesDmPeerViaUserQueue_andSkipsSelfChat() {
        ChatRoomDocument dmRoom = dmRoom(ChatRoomDocument.buildDirectKey(callerId, peerId), 0L);
        ChatRoomMemberDocument callerMember = member(callerId, 0L);
        UUID clientMsgId = UUID.randomUUID();

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(dmRoom, callerMember, null));
        when(chatMessageValidator.validateAndNormalizeContent("Hello")).thenReturn("Hello");
        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, clientMsgId))
                .thenReturn(Optional.empty());
        when(chatRoomSequenceRepository.nextSequence(roomId)).thenReturn(1L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(callerId, new AccountSummary(callerId, "Khang", "k@go.local", null, true)));

        messageService.sendMessage(roomId, callerId, new SendChatMessageRequest(clientMsgId, "Hello"));

        verify(realtimePublisher).publishToRoom(eq(roomId), eq(null), any(ChatEventPayload.class));
        ArgumentCaptor<ChatEventPayload> userPayload = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToUser(eq(peerId), userPayload.capture());
        assertThat(userPayload.getValue().eventType()).isEqualTo(ChatEventType.MESSAGE_CREATED);
        assertThat(userPayload.getValue().roomId()).isEqualTo(roomId);
    }

    @Test
    void sendMessage_notifiesOtherActiveGroupMembersViaUserQueue_andSkipsSender() {
        ChatRoomDocument groupRoom = new ChatRoomDocument();
        groupRoom.setId(roomId);
        groupRoom.setRoomType(ChatRoomType.GROUP);
        groupRoom.setLastSeq(0L);

        ChatRoomMemberDocument senderMember = member(callerId, 0L);
        ChatRoomMemberDocument otherMember = member(peerId, 0L);
        UUID thirdId = UUID.randomUUID();
        ChatRoomMemberDocument thirdMember = member(thirdId, 0L);
        UUID clientMsgId = UUID.randomUUID();

        when(chatAccessPolicy.requireCanSendMessage(roomId, callerId))
                .thenReturn(new AuthorizedRoomContext(groupRoom, senderMember, null));
        when(chatMessageValidator.validateAndNormalizeContent("Group ping")).thenReturn("Group ping");
        when(chatMessageRepository.findByRoomIdAndClientMessageId(roomId, clientMsgId))
                .thenReturn(Optional.empty());
        when(chatRoomSequenceRepository.nextSequence(roomId)).thenReturn(1L);
        when(chatMessageRepository.save(any(ChatMessageDocument.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(accountQueryService.findAccountSummariesByIds(any()))
                .thenReturn(Map.of(callerId, new AccountSummary(callerId, "Luan", "l@go.local", null, true)));
        when(chatRoomMemberRepository.findByRoomIdAndStatusOrderByJoinedAtAsc(roomId, ChatMemberStatus.ACTIVE))
                .thenReturn(List.of(senderMember, otherMember, thirdMember));

        messageService.sendMessage(roomId, callerId, new SendChatMessageRequest(clientMsgId, "Group ping"));

        verify(realtimePublisher, never()).publishToUser(eq(callerId), any(ChatEventPayload.class));
        ArgumentCaptor<ChatEventPayload> peerPayload = ArgumentCaptor.forClass(ChatEventPayload.class);
        verify(realtimePublisher).publishToUser(eq(peerId), peerPayload.capture());
        verify(realtimePublisher).publishToUser(eq(thirdId), any(ChatEventPayload.class));
        assertThat(peerPayload.getValue().eventType()).isEqualTo(ChatEventType.MESSAGE_CREATED);
        assertThat(peerPayload.getValue().roomId()).isEqualTo(roomId);
    }

    private ChatRoomDocument dmRoom(String directKey, long lastSeq) {
        ChatRoomDocument room = new ChatRoomDocument();
        room.setId(roomId);
        room.setRoomType(ChatRoomType.DM);
        room.setDirectKey(directKey);
        room.setLastSeq(lastSeq);
        return room;
    }

    private ChatRoomMemberDocument member(UUID accountId, long lastReadSeq) {
        ChatRoomMemberDocument m = new ChatRoomMemberDocument();
        m.setId(UUID.randomUUID());
        m.setRoomId(roomId);
        m.setAccountId(accountId);
        m.setRoomRole(ChatRoomRole.MEMBER);
        m.setStatus(ChatMemberStatus.ACTIVE);
        m.setLastReadSeq(lastReadSeq);
        return m;
    }
}
