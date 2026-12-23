package com.go.go.chat.service;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.dto.ChatReadStateResponse;
import com.go.go.chat.dto.ChatReadStateUpdateRequest;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.entities.DirectKey;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatRoomSequenceRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.exception.FieldValidationException;
import com.go.go.exception.ResourceNotFoundException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

/** Updates per-member read watermarks monotonically using MongoDB atomic {@code $max}. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatReadStateServiceImpl implements ChatReadStateService {

    private final ChatAccessPolicy chatAccessPolicy;
    private final ChatRoomSequenceRepository chatRoomSequenceRepository;
    private final ObjectProvider<ChatRealtimePublisher> chatRealtimePublisherProvider;
    private final ChatMetrics chatMetrics;

    /**
     * Advances the caller's read watermark up to at most the room's current {@code lastSeq},
     * never regressing if an older request arrives out of order.
     */
    @Override
    public ChatReadStateResponse updateReadState(
            UUID roomId, UUID callerAccountId, ChatReadStateUpdateRequest request) {
        if (request == null || request.lastReadSeq() == null || request.lastReadSeq() < 0) {
            throw new FieldValidationException("lastReadSeq", "lastReadSeq must be greater than or equal to 0");
        }

        AuthorizedRoomContext ctx = chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        ChatRoomDocument room = ctx.room();
        long previousLastReadSeq = ctx.member().getLastReadSeq();
        long roomLastSeq = room.getLastSeq();
        long clampedSeq = Math.min(Math.max(0L, request.lastReadSeq()), roomLastSeq);

        try {
            ChatRoomMemberDocument updated = chatRoomSequenceRepository
                    .advanceMemberLastReadSeq(roomId, callerAccountId, clampedSeq)
                    .orElseThrow(() -> new ResourceNotFoundException("Chat room was not found"));
            if (updated.getLastReadSeq() > previousLastReadSeq) {
                broadcastReadStateIfApplicable(room, callerAccountId, updated.getLastReadSeq());
            }
            return new ChatReadStateResponse(
                    roomId,
                    updated.getLastReadSeq(),
                    roomLastSeq,
                    updated.computeUnreadCount(roomLastSeq));
        } catch (DataAccessException ex) {
            chatMetrics.incrementDbWriteError("read_state_update");
            throw ex;
        }
    }

    /**
     * Broadcasts {@link ChatEventType#READ_STATE_UPDATED} for 1:1 DM (excluding Self-Chat) and GROUP
     * rooms, or pushes {@link ChatEventType#CHANNEL_READ_STATE_UPDATED} to the caller's sessions for CHANNEL.
     */
    private void broadcastReadStateIfApplicable(
            ChatRoomDocument room, UUID callerAccountId, long newLastReadSeq) {
        ChatRealtimePublisher publisher = chatRealtimePublisherProvider.getIfAvailable();
        if (publisher == null) {
            return;
        }
        UUID projectId = room.getProjectId();
        if (room.getRoomType() == ChatRoomType.CHANNEL) {
            try {
                publisher.publishToUser(
                        callerAccountId,
                        new ChatEventPayload(
                                ChatEventType.CHANNEL_READ_STATE_UPDATED,
                                room.getId(),
                                projectId,
                                Instant.now(),
                                Map.of(
                                        "roomId", room.getId(),
                                        "accountId", callerAccountId,
                                        "lastReadSeq", newLastReadSeq)));
            } catch (RuntimeException ex) {
                log.warn(
                        "Failed to push CHANNEL_READ_STATE_UPDATED for roomId={}, accountId={}",
                        room.getId(),
                        callerAccountId,
                        ex);
                chatMetrics.incrementWsBroadcastError(ChatEventType.CHANNEL_READ_STATE_UPDATED.name());
            }
            return;
        }
        if (room.getRoomType() != ChatRoomType.DM && room.getRoomType() != ChatRoomType.GROUP) {
            return;
        }
        if (room.getRoomType() == ChatRoomType.DM
                && room.parsedDirectKey().map(DirectKey::isSelfChat).orElse(false)) {
            return;
        }
        try {
            Instant now = Instant.now();
            publisher.publishToRoom(
                    room.getId(),
                    projectId,
                    new ChatEventPayload(
                            ChatEventType.READ_STATE_UPDATED,
                            room.getId(),
                            projectId,
                            now,
                            Map.of(
                                    "roomId", room.getId(),
                                    "accountId", callerAccountId,
                                    "lastReadSeq", newLastReadSeq)));
        } catch (RuntimeException ex) {
            log.warn("Failed to broadcast READ_STATE_UPDATED for roomId={}, accountId={}",
                    room.getId(), callerAccountId, ex);
            chatMetrics.incrementWsBroadcastError(ChatEventType.READ_STATE_UPDATED.name());
        }
    }
}
