package com.go.go.chat.service;

import com.go.go.chat.dto.ChatMessageReactionResponse;
import com.go.go.chat.dto.PutChatMessageReactionRequest;
import com.go.go.chat.entities.ChatMessageReactionDocument;
import com.go.go.chat.policy.ChatMessageReactionCatalog;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Service contract for putting and removing reactions on chat messages. */
public interface ChatMessageReactionService {

    ChatMessageReactionResponse putReaction(
            UUID roomId, UUID messageId, UUID callerAccountId, PutChatMessageReactionRequest request);

    ChatMessageReactionResponse removeReaction(UUID roomId, UUID messageId, UUID callerAccountId);

    /** Aggregates normalized reaction emojis in stable order, omitting zero counts. */
    static Map<String, Long> aggregateCounts(List<ChatMessageReactionDocument> chatMessageReactions) {
        if (chatMessageReactions == null || chatMessageReactions.isEmpty()) {
            return Map.of();
        }
        Map<String, Long> countsByEmoji = new LinkedHashMap<>();
        for (ChatMessageReactionDocument chatMessageReaction : chatMessageReactions) {
            String normalizedEmoji =
                    ChatMessageReactionCatalog.normalizeStoredReaction(chatMessageReaction.getReactionType());
            if (normalizedEmoji != null) {
                countsByEmoji.merge(normalizedEmoji, 1L, Long::sum);
            }
        }
        if (countsByEmoji.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(countsByEmoji);
    }

    /** Resolves the caller's normalized reaction emoji from a list of message reaction documents. */
    static String resolveMyReaction(
            List<ChatMessageReactionDocument> chatMessageReactions, UUID callerAccountId) {
        if (chatMessageReactions == null || chatMessageReactions.isEmpty() || callerAccountId == null) {
            return null;
        }
        for (ChatMessageReactionDocument chatMessageReaction : chatMessageReactions) {
            if (callerAccountId.equals(chatMessageReaction.getAccountId())) {
                return ChatMessageReactionCatalog.normalizeStoredReaction(chatMessageReaction.getReactionType());
            }
        }
        return null;
    }
}
