package com.go.go.chat.service;

import com.go.go.chat.contract.ChatMessageResponse;
import com.go.go.chat.dto.ChatHideMessageResponse;
import com.go.go.chat.dto.ChatMessagePageResponse;
import com.go.go.chat.dto.ChatSharedLinkResponse;
import com.go.go.chat.dto.SendChatMessageRequest;
import com.go.go.chat.dto.UpdateChatMessageRequest;
import com.go.go.chat.enums.ChatSystemEventType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Service contract for sending, loading, searching, editing, and soft-revoking room messages. */
public interface ChatMessageService {

    record SendMessageResult(ChatMessageResponse message, boolean created) {
    }

    SendMessageResult sendMessage(UUID roomId, UUID callerAccountId, SendChatMessageRequest request);

    ChatMessagePageResponse getMessages(
            UUID roomId, UUID callerAccountId, Long beforeSeq, Long afterSeq, Integer requestedLimit);

    default List<ChatMessageResponse> searchMessages(
            UUID roomId, UUID callerAccountId, String query, Integer limit) {
        return searchMessages(roomId, callerAccountId, query, null, null, null, limit);
    }

    List<ChatMessageResponse> searchMessages(
            UUID roomId,
            UUID callerAccountId,
            String query,
            UUID senderAccountId,
            Instant from,
            Instant to,
            Integer limit);

    default List<ChatSharedLinkResponse> listSharedLinks(UUID roomId, UUID callerAccountId, Integer limit) {
        return listSharedLinks(roomId, callerAccountId, limit, null);
    }

    List<ChatSharedLinkResponse> listSharedLinks(
            UUID roomId, UUID callerAccountId, Integer limit, Long beforeSeq);

    List<ChatMessageResponse> listPinnedMessages(UUID roomId, UUID callerAccountId);

    ChatMessageResponse pinMessage(UUID roomId, UUID messageId, UUID callerAccountId);

    ChatMessageResponse unpinMessage(UUID roomId, UUID messageId, UUID callerAccountId);

    ChatMessageResponse updateMessage(
            UUID roomId, UUID messageId, UUID callerAccountId, UpdateChatMessageRequest request);

    ChatMessageResponse revokeMessage(UUID roomId, UUID messageId, UUID callerAccountId);

    ChatHideMessageResponse hideMessageForMe(UUID roomId, UUID messageId, UUID callerAccountId);

    ChatMessageResponse recordSystemEvent(
            UUID roomId,
            UUID projectId,
            UUID actorAccountId,
            ChatSystemEventType eventType,
            UUID targetAccountId,
            Instant now);
}
