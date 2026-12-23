package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatAttachmentDocument;
import com.go.go.chat.enums.ChatAttachmentMediaKind;
import com.go.go.chat.enums.ChatAttachmentStatus;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ChatAttachmentRepository extends MongoRepository<ChatAttachmentDocument, UUID> {

    Optional<ChatAttachmentDocument> findByIdAndRoomId(UUID id, UUID roomId);

    List<ChatAttachmentDocument> findByRoomIdAndIdIn(UUID roomId, Collection<UUID> ids);

    List<ChatAttachmentDocument> findByTargetTypeAndTargetIdIn(
            ChatAttachmentTargetType targetType, Collection<UUID> targetIds);

    List<ChatAttachmentDocument> findByStatusAndCreatedAtBefore(ChatAttachmentStatus status, Instant cutoff);

    List<ChatAttachmentDocument> findByRoomIdAndTargetTypeAndStatusAndMediaKindOrderByAttachedAtDesc(
            UUID roomId,
            ChatAttachmentTargetType targetType,
            ChatAttachmentStatus status,
            ChatAttachmentMediaKind mediaKind,
            Pageable pageable);

    List<ChatAttachmentDocument> findByRoomIdAndTargetTypeAndStatusOrderByAttachedAtDesc(
            UUID roomId,
            ChatAttachmentTargetType targetType,
            ChatAttachmentStatus status,
            Pageable pageable);

    List<ChatAttachmentDocument> findByRoomIdAndTargetTypeAndStatusAndMediaKindAndAttachedAtBeforeOrderByAttachedAtDesc(
            UUID roomId,
            ChatAttachmentTargetType targetType,
            ChatAttachmentStatus status,
            ChatAttachmentMediaKind mediaKind,
            Instant beforeAttachedAt,
            Pageable pageable);

    List<ChatAttachmentDocument> findByRoomIdAndTargetTypeAndStatusAndAttachedAtBeforeOrderByAttachedAtDesc(
            UUID roomId,
            ChatAttachmentTargetType targetType,
            ChatAttachmentStatus status,
            Instant beforeAttachedAt,
            Pageable pageable);
}
