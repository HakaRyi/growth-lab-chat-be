package com.go.go.chat.service;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.dto.ChatRoomMuteResponse;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatRoomMemberRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

/** Updates per-member room mute preference and syncs it across the caller's active sessions. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatRoomMuteServiceImpl implements ChatRoomMuteService {

    private final ChatAccessPolicy chatAccessPolicy;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ObjectProvider<ChatRealtimePublisher> chatRealtimePublisherProvider;
    private final ChatMetrics chatMetrics;

    @Override
    public ChatRoomMuteResponse updateRoomMute(UUID roomId, UUID callerAccountId, boolean muted) {
        AuthorizedRoomContext roomContext = chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        ChatRoomMemberDocument membership = roomContext.member();

        if (membership.isMuted() != muted) {
            membership.setMuted(muted);
            try {
                chatRoomMemberRepository.save(membership);
            } catch (DataAccessException ex) {
                chatMetrics.incrementDbWriteError("room_mute_update");
                throw ex;
            }
        }

        ChatRoomMuteResponse muteResponse = new ChatRoomMuteResponse(roomId, muted);
        publishUserMuteUpdate(callerAccountId, roomId, roomContext.room().getProjectId(), muteResponse);
        return muteResponse;
    }

    private void publishUserMuteUpdate(
            UUID callerAccountId, UUID roomId, UUID projectId, ChatRoomMuteResponse muteResponse) {
        ChatRealtimePublisher realtimePublisher = chatRealtimePublisherProvider.getIfAvailable();
        if (realtimePublisher == null) {
            return;
        }
        try {
            realtimePublisher.publishToUser(
                    callerAccountId,
                    new ChatEventPayload(
                            ChatEventType.ROOM_MUTE_UPDATED,
                            roomId,
                            projectId,
                            Instant.now(),
                            muteResponse));
        } catch (RuntimeException ex) {
            log.warn(
                    "Failed to push ROOM_MUTE_UPDATED for roomId={}, callerAccountId={}",
                    roomId,
                    callerAccountId,
                    ex);
            chatMetrics.incrementWsBroadcastError(ChatEventType.ROOM_MUTE_UPDATED.name());
        }
    }
}
