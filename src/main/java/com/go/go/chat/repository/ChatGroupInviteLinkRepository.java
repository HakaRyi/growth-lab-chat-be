package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatGroupInviteLinkDocument;
import com.go.go.chat.enums.ChatGroupInviteLinkStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Spring Data MongoDB repository for {@code chat_group_invite_links}. */
public interface ChatGroupInviteLinkRepository extends MongoRepository<ChatGroupInviteLinkDocument, UUID> {

    Optional<ChatGroupInviteLinkDocument> findByTokenHash(String tokenHash);

    Optional<ChatGroupInviteLinkDocument> findByIdAndRoomId(UUID id, UUID roomId);

    List<ChatGroupInviteLinkDocument> findByRoomIdOrderByCreatedAtDesc(UUID roomId);

    long countByRoomIdAndStatus(UUID roomId, ChatGroupInviteLinkStatus status);
}
