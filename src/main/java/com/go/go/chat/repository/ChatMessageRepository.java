package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatMessageDocument;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

/** Spring Data MongoDB repository for {@code chat_messages}. */
public interface ChatMessageRepository extends MongoRepository<ChatMessageDocument, UUID> {

    Optional<ChatMessageDocument> findByRoomIdAndClientMessageId(UUID roomId, UUID clientMessageId);

    Optional<ChatMessageDocument> findByIdAndRoomId(UUID id, UUID roomId);

    List<ChatMessageDocument> findByRoomIdAndIdIn(UUID roomId, Collection<UUID> ids);

    Slice<ChatMessageDocument> findByRoomIdOrderBySeqDesc(UUID roomId, Pageable pageable);

    Slice<ChatMessageDocument> findByRoomIdAndSeqLessThanOrderBySeqDesc(UUID roomId, long beforeSeq, Pageable pageable);

    Slice<ChatMessageDocument> findByRoomIdAndSeqGreaterThanOrderBySeqDesc(
            UUID roomId, long visibleFromSeq, Pageable pageable);

    @Query(value = "{ 'roomId': ?0, 'seq': { '$gt': ?1, '$lt': ?2 } }", sort = "{ 'seq': -1 }")
    Slice<ChatMessageDocument> findByRoomIdAndSeqGreaterThanAndSeqLessThanOrderBySeqDesc(
            UUID roomId, long visibleFromSeq, long beforeSeq, Pageable pageable);

    Slice<ChatMessageDocument> findByRoomIdAndSeqGreaterThanOrderBySeqAsc(
            UUID roomId, long afterSeq, Pageable pageable);

    @Query(
            value = "{ 'roomId': ?0, 'seq': { '$gt': ?1 }, 'revokedAt': null, 'content': { '$regex': ?2, '$options': 'i' } }",
            sort = "{ 'seq': -1 }")
    Slice<ChatMessageDocument> searchActiveMessages(
            UUID roomId, long visibleFromSeq, String regex, Pageable pageable);

    @Query(
            value = "{ 'roomId': ?0, 'hiddenByAccountIds': { '$ne': ?1 } }",
            sort = "{ 'seq': -1 }")
    Slice<ChatMessageDocument> findVisibleLatestByRoomId(
            UUID roomId, UUID callerAccountId, Pageable pageable);

    @Query(
            value = "{ 'roomId': ?0, 'seq': { '$lt': ?1 }, 'hiddenByAccountIds': { '$ne': ?2 } }",
            sort = "{ 'seq': -1 }")
    Slice<ChatMessageDocument> findVisibleBeforeSeq(
            UUID roomId, long beforeSeq, UUID callerAccountId, Pageable pageable);

    @Query(
            value = "{ 'roomId': ?0, 'seq': { '$gt': ?1 }, 'hiddenByAccountIds': { '$ne': ?2 } }",
            sort = "{ 'seq': -1 }")
    Slice<ChatMessageDocument> findVisibleAfterVisibleFrom(
            UUID roomId, long visibleFromSeq, UUID callerAccountId, Pageable pageable);

    @Query(
            value = "{ 'roomId': ?0, 'seq': { '$gt': ?1, '$lt': ?2 }, 'hiddenByAccountIds': { '$ne': ?3 } }",
            sort = "{ 'seq': -1 }")
    Slice<ChatMessageDocument> findVisibleBetweenSeq(
            UUID roomId, long visibleFromSeq, long beforeSeq, UUID callerAccountId, Pageable pageable);

    @Query(
            value = "{ 'roomId': ?0, 'seq': { '$gt': ?1 }, 'hiddenByAccountIds': { '$ne': ?2 } }",
            sort = "{ 'seq': 1 }")
    Slice<ChatMessageDocument> findVisibleAfterSeqAsc(
            UUID roomId, long afterSeq, UUID callerAccountId, Pageable pageable);

    @Query(
            value = "{ 'roomId': ?0, 'seq': { '$gt': ?1 }, 'revokedAt': null, 'content': { '$regex': ?2, '$options': 'i' }, 'hiddenByAccountIds': { '$ne': ?3 } }",
            sort = "{ 'seq': -1 }")
    Slice<ChatMessageDocument> searchActiveVisibleMessages(
            UUID roomId, long visibleFromSeq, String regex, UUID callerAccountId, Pageable pageable);

    @Query(
            value = "{ 'roomId': ?0, 'seq': { '$gt': ?1, '$lt': ?2 }, 'revokedAt': null, 'content': { '$regex': ?3, '$options': 'i' }, 'hiddenByAccountIds': { '$ne': ?4 } }",
            sort = "{ 'seq': -1 }")
    Slice<ChatMessageDocument> searchActiveVisibleMessagesBeforeSeq(
            UUID roomId, long visibleFromSeq, long beforeSeq, String regex, UUID callerAccountId, Pageable pageable);

    long countByRoomIdAndPinnedAtIsNotNullAndRevokedAtIsNull(UUID roomId);

    @Query(
            value = "{ 'roomId': ?0, 'seq': { '$gt': ?1 }, 'pinnedAt': { '$ne': null }, 'revokedAt': null, 'hiddenByAccountIds': { '$ne': ?2 } }",
            sort = "{ 'pinnedAt': -1 }")
    List<ChatMessageDocument> findVisiblePinnedMessages(
            UUID roomId, long visibleFromSeq, UUID callerAccountId);
}
