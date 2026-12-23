package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatChannelPostCommentDocument;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ChatChannelPostCommentRepository extends MongoRepository<ChatChannelPostCommentDocument, UUID> {

    Optional<ChatChannelPostCommentDocument> findByPostIdAndClientCommentId(UUID postId, UUID clientCommentId);

    Optional<ChatChannelPostCommentDocument> findByIdAndPostIdAndChannelId(UUID id, UUID postId, UUID channelId);

    List<ChatChannelPostCommentDocument> findByPostIdAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(UUID postId);

    List<ChatChannelPostCommentDocument> findByPostIdOrderByCreatedAtAscIdAsc(UUID postId);

    boolean existsByPostIdAndParentCommentIdAndDeletedAtIsNull(UUID postId, UUID parentCommentId);

    List<ChatChannelPostCommentDocument> findByPostIdInAndDeletedAtIsNull(Collection<UUID> postIds);

    long countByPostIdAndDeletedAtIsNull(UUID postId);
}
