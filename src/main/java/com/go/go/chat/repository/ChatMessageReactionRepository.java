package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatMessageReactionDocument;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Spring Data MongoDB repository for {@code chat_message_reactions}. */
public interface ChatMessageReactionRepository extends MongoRepository<ChatMessageReactionDocument, UUID> {

    Optional<ChatMessageReactionDocument> findByMessageIdAndAccountId(UUID messageId, UUID accountId);

    List<ChatMessageReactionDocument> findByRoomIdAndMessageId(UUID roomId, UUID messageId);

    List<ChatMessageReactionDocument> findByRoomIdAndMessageIdIn(UUID roomId, Collection<UUID> messageIds);

    long deleteByMessageIdAndAccountId(UUID messageId, UUID accountId);
}
