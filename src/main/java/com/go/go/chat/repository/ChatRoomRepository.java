package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.enums.ChatRoomType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Spring Data MongoDB repository for {@code chat_rooms}. */
public interface ChatRoomRepository extends MongoRepository<ChatRoomDocument, UUID> {

    Optional<ChatRoomDocument> findByDirectKey(String directKey);

    Optional<ChatRoomDocument> findByIdAndProjectIdAndRoomType(UUID id, UUID projectId, ChatRoomType roomType);

    Optional<ChatRoomDocument> findByIdAndProjectIdIsNullAndRoomType(UUID id, ChatRoomType roomType);

    Optional<ChatRoomDocument> findByProjectIdAndRoomTypeAndIsDefaultTrue(UUID projectId, ChatRoomType roomType);

    List<ChatRoomDocument> findByRoomTypeAndIsDefaultTrue(ChatRoomType roomType);

    Optional<ChatRoomDocument> findByProjectIdAndRoomTypeAndNameKey(
            UUID projectId, ChatRoomType roomType, String nameKey);

    Optional<ChatRoomDocument> findByCreatedByAndIdempotencyKey(UUID createdBy, String idempotencyKey);

    List<ChatRoomDocument> findByProjectIdAndRoomTypeAndArchivedAtIsNullOrderByUpdatedAtDesc(
            UUID projectId, ChatRoomType roomType);

    List<ChatRoomDocument> findByProjectIdAndRoomTypeAndArchivedAtIsNotNullOrderByUpdatedAtDesc(
            UUID projectId, ChatRoomType roomType);

    List<ChatRoomDocument> findByIdInAndProjectIdIsNullAndRoomTypeAndArchivedAtIsNullOrderByUpdatedAtDesc(
            Collection<UUID> ids, ChatRoomType roomType);

    List<ChatRoomDocument> findByIdInAndProjectIdIsNullAndRoomTypeAndArchivedAtIsNotNullOrderByUpdatedAtDesc(
            Collection<UUID> ids, ChatRoomType roomType);

    List<ChatRoomDocument> findByProjectIdAndArchivedAtIsNull(UUID projectId);

    List<ChatRoomDocument> findByIdInAndRoomType(Collection<UUID> ids, ChatRoomType roomType);

    List<ChatRoomDocument> findByIdInAndRoomTypeIn(Collection<UUID> ids, Collection<ChatRoomType> roomTypes);

    long countByProjectIdAndArchivedAtIsNull(UUID projectId);
}
