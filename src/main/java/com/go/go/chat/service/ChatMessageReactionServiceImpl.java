package com.go.go.chat.service;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.dto.ChatMessageReactionChangedEvent;
import com.go.go.chat.dto.ChatMessageReactionResponse;
import com.go.go.chat.dto.PutChatMessageReactionRequest;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatMessageReactionDocument;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.policy.ChatMessageReactionCatalog;
import com.go.go.chat.repository.ChatMessageReactionRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.ErrorCode;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.ResourceNotFoundException;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/** Handles put/remove reactions on 1:1 DM and Self-Chat messages and broadcasts updates. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatMessageReactionServiceImpl implements ChatMessageReactionService {

    private final ChatAccessPolicy chatAccessPolicy;
    private final ChatMessageRepository chatMessageRepository;
    private final ChatMessageReactionRepository chatMessageReactionRepository;
    private final ObjectProvider<ChatRealtimePublisher> chatRealtimePublisherProvider;
    private final ChatMetrics chatMetrics;

    /**
     * Adds or updates the caller's single reaction on an active message (idempotent when unchanged).
     */
    @Override
    public ChatMessageReactionResponse putReaction(
            UUID roomId, UUID messageId, UUID callerAccountId, PutChatMessageReactionRequest request) {
        String normalizedReaction =
                ChatMessageReactionCatalog.normalizeAndValidate(request != null ? request.reactionType() : null);

        AuthorizedRoomContext roomAccess = chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId);
        loadReactableMessage(roomId, messageId, roomAccess);

        Instant now = Instant.now();
        boolean changed = upsertReaction(roomId, messageId, callerAccountId, normalizedReaction, now);

        Map<String, Long> reactionCounts =
                ChatMessageReactionService.aggregateCounts(
                        chatMessageReactionRepository.findByRoomIdAndMessageId(roomId, messageId));

        if (changed) {
            broadcastReactionChanged(
                    roomId,
                    roomAccess.room().getProjectId(),
                    now,
                    new ChatMessageReactionChangedEvent(
                            messageId, roomId, callerAccountId, normalizedReaction, reactionCounts));
        }

        return new ChatMessageReactionResponse(messageId, roomId, reactionCounts, normalizedReaction);
    }

    /**
     * Removes the caller's reaction from an active message if one exists.
     */
    @Override
    public ChatMessageReactionResponse removeReaction(UUID roomId, UUID messageId, UUID callerAccountId) {
        AuthorizedRoomContext roomAccess = chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId);
        loadReactableMessage(roomId, messageId, roomAccess);

        long deleted;
        try {
            deleted = chatMessageReactionRepository.deleteByMessageIdAndAccountId(messageId, callerAccountId);
        } catch (DataAccessException ex) {
            chatMetrics.incrementDbWriteError("message_reaction_remove");
            throw ex;
        }

        Map<String, Long> reactionCounts =
                ChatMessageReactionService.aggregateCounts(
                        chatMessageReactionRepository.findByRoomIdAndMessageId(roomId, messageId));

        if (deleted > 0) {
            broadcastReactionChanged(
                    roomId,
                    roomAccess.room().getProjectId(),
                    Instant.now(),
                    new ChatMessageReactionChangedEvent(messageId, roomId, callerAccountId, null, reactionCounts));
        }

        return new ChatMessageReactionResponse(messageId, roomId, reactionCounts, null);
    }

    private ChatMessageDocument loadReactableMessage(UUID roomId, UUID messageId, AuthorizedRoomContext ctx) {
        if (messageId == null) {
            throw new ResourceNotFoundException("Chat message was not found");
        }
        ChatMessageDocument message = chatMessageRepository
                .findByIdAndRoomId(messageId, roomId)
                .orElseThrow(() -> new ResourceNotFoundException("Chat message was not found"));
        Long visibleFromSeq = ctx.member() != null ? ctx.member().getVisibleFromSeq() : null;
        if (visibleFromSeq != null && message.getSeq() <= visibleFromSeq) {
            throw new ResourceNotFoundException("Chat message was not found");
        }
        if (message.isHiddenFor(ctx.member() != null ? ctx.member().getAccountId() : null)) {
            throw new ResourceNotFoundException("Chat message was not found");
        }
        if (message.isRevoked()) {
            throw new BusinessConflictException(
                    ErrorCode.MESSAGE_ALREADY_REVOKED, "Cannot react to a revoked message");
        }
        if (message.isSystemMessage()) {
            throw new BusinessConflictException(
                    ErrorCode.VALIDATION_FAILED, "Cannot react to a system message");
        }
        return message;
    }

    private boolean upsertReaction(
            UUID roomId,
            UUID messageId,
            UUID callerAccountId,
            String normalizedReaction,
            Instant now) {
        Optional<ChatMessageReactionDocument> existingReactionOptional =
                chatMessageReactionRepository.findByMessageIdAndAccountId(messageId, callerAccountId);
        if (existingReactionOptional.isPresent()) {
            ChatMessageReactionDocument existingReaction = existingReactionOptional.get();
            String existingEmoji =
                    ChatMessageReactionCatalog.normalizeStoredReaction(existingReaction.getReactionType());
            if (Objects.equals(existingEmoji, normalizedReaction)) {
                return false;
            }
            existingReaction.setReactionType(normalizedReaction);
            existingReaction.setUpdatedAt(now);
            saveWithMetrics(existingReaction);
            return true;
        }

        ChatMessageReactionDocument newReaction = new ChatMessageReactionDocument();
        newReaction.setId(UUID.randomUUID());
        newReaction.setRoomId(roomId);
        newReaction.setMessageId(messageId);
        newReaction.setAccountId(callerAccountId);
        newReaction.setReactionType(normalizedReaction);
        newReaction.setCreatedAt(now);
        newReaction.setUpdatedAt(now);
        try {
            chatMessageReactionRepository.save(newReaction);
            return true;
        } catch (DuplicateKeyException ex) {
            ChatMessageReactionDocument duplicateReaction = chatMessageReactionRepository
                    .findByMessageIdAndAccountId(messageId, callerAccountId)
                    .orElseThrow(() -> ex);
            String existingEmoji =
                    ChatMessageReactionCatalog.normalizeStoredReaction(duplicateReaction.getReactionType());
            if (Objects.equals(existingEmoji, normalizedReaction)) {
                return false;
            }
            duplicateReaction.setReactionType(normalizedReaction);
            duplicateReaction.setUpdatedAt(now);
            saveWithMetrics(duplicateReaction);
            return true;
        } catch (DataAccessException ex) {
            chatMetrics.incrementDbWriteError("message_reaction_put");
            throw ex;
        }
    }

    private void saveWithMetrics(ChatMessageReactionDocument document) {
        try {
            chatMessageReactionRepository.save(document);
        } catch (DataAccessException ex) {
            chatMetrics.incrementDbWriteError("message_reaction_put");
            throw ex;
        }
    }

    private void broadcastReactionChanged(
            UUID roomId, UUID projectId, Instant timestamp, ChatMessageReactionChangedEvent eventData) {
        ChatRealtimePublisher publisher = chatRealtimePublisherProvider.getIfAvailable();
        if (publisher == null) {
            return;
        }
        try {
            publisher.publishToRoom(
                    roomId,
                    projectId,
                    new ChatEventPayload(
                            ChatEventType.MESSAGE_REACTION_CHANGED, roomId, projectId, timestamp, eventData));
        } catch (RuntimeException ex) {
            log.warn("Failed to broadcast MESSAGE_REACTION_CHANGED for roomId={}, messageId={}",
                    roomId, eventData.messageId(), ex);
            chatMetrics.incrementWsBroadcastError(ChatEventType.MESSAGE_REACTION_CHANGED.name());
        }
    }
}
