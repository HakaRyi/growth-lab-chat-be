package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Spring Data MongoDB repository for {@code chat_room_members}. */
public interface ChatRoomMemberRepository extends MongoRepository<ChatRoomMemberDocument, UUID> {

    Optional<ChatRoomMemberDocument> findByRoomIdAndAccountId(UUID roomId, UUID accountId);

    Optional<ChatRoomMemberDocument> findByRoomIdAndAccountIdAndStatus(
            UUID roomId, UUID accountId, ChatMemberStatus status);

    List<ChatRoomMemberDocument> findByRoomIdAndStatusOrderByJoinedAtAsc(UUID roomId, ChatMemberStatus status);

    List<ChatRoomMemberDocument> findByRoomIdInAndStatus(Collection<UUID> roomIds, ChatMemberStatus status);

    List<ChatRoomMemberDocument> findByAccountIdAndStatus(UUID accountId, ChatMemberStatus status);

    List<ChatRoomMemberDocument> findByAccountIdAndStatusAndProjectId(
            UUID accountId, ChatMemberStatus status, UUID projectId);

    List<ChatRoomMemberDocument> findByAccountIdAndStatusInAndProjectId(
            UUID accountId, Collection<ChatMemberStatus> statuses, UUID projectId);

    long countByRoomIdAndStatus(UUID roomId, ChatMemberStatus status);

    long countByRoomIdAndStatusAndRoomRole(UUID roomId, ChatMemberStatus status, ChatRoomRole roomRole);
}
