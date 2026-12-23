package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatChannelPostReactionDocument;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Spring Data MongoDB repository for {@code chat_channel_post_reactions}. */
public interface ChatChannelPostReactionRepository extends MongoRepository<ChatChannelPostReactionDocument, UUID> {

    Optional<ChatChannelPostReactionDocument> findByPostIdAndAccountId(UUID postId, UUID accountId);

    List<ChatChannelPostReactionDocument> findByPostId(UUID postId);

    List<ChatChannelPostReactionDocument> findByPostIdIn(Collection<UUID> postIds);

    long deleteByPostIdAndAccountId(UUID postId, UUID accountId);
}
