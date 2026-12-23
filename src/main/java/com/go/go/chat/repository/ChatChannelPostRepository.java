package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatChannelPostDocument;
import com.go.go.chat.enums.ChatChannelPostStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

/** Spring Data MongoDB repository for {@code chat_channel_posts}. */
public interface ChatChannelPostRepository
        extends MongoRepository<ChatChannelPostDocument, UUID>, ChatChannelPostRepositoryCustom {

    Optional<ChatChannelPostDocument> findByChannelIdAndClientPostId(UUID channelId, UUID clientPostId);

    Optional<ChatChannelPostDocument> findByIdAndChannelId(UUID id, UUID channelId);

    @Query(
            value = "{ 'channelId': ?0, '$or': [ { 'publicationStatus': 'PUBLISHED' }, { 'publicationStatus': { '$exists': false } }, { 'publicationStatus': null } ] }",
            sort = "{ 'createdAt': -1, '_id': -1 }")
    Slice<ChatChannelPostDocument> findByChannelIdOrderByCreatedAtDescIdDesc(UUID channelId, Pageable pageable);

    @Query(
            value = "{ 'channelId': ?0, '$and': [ { '$or': [ { 'publicationStatus': 'PUBLISHED' }, { 'publicationStatus': { '$exists': false } }, { 'publicationStatus': null } ] }, { '$or': [ { 'createdAt': { '$lt': ?1 } }, { 'createdAt': ?1, '_id': { '$lt': ?2 } } ] } ] }",
            sort = "{ 'createdAt': -1, '_id': -1 }")
    Slice<ChatChannelPostDocument> findPageByChannelIdBeforeCursor(
            UUID channelId, Instant beforeCreatedAt, UUID beforeId, Pageable pageable);

    List<ChatChannelPostDocument> findByChannelIdAndPinnedAtIsNotNullAndDeletedAtIsNullOrderByPinnedAtDesc(
            UUID channelId);

    long countByChannelIdAndPinnedAtIsNotNullAndDeletedAtIsNull(UUID channelId);

    @Query(
            value = "{ 'channelId': ?0, 'deletedAt': null, '$and': [ { '$or': [ { 'publicationStatus': 'PUBLISHED' }, { 'publicationStatus': { '$exists': false } }, { 'publicationStatus': null } ] }, { '$or': [ { 'title': { '$regex': ?1, '$options': 'i' } }, { 'content': { '$regex': ?1, '$options': 'i' } } ] } ] }",
            sort = "{ 'createdAt': -1, '_id': -1 }")
    List<ChatChannelPostDocument> searchActivePosts(UUID channelId, String escapedPattern, Pageable pageable);

    @Query(
            value = "{ 'channelId': ?0, 'authorAccountId': ?1, 'deletedAt': null, 'publicationStatus': { '$in': ?2 } }",
            sort = "{ 'scheduledAt': 1, 'createdAt': -1 }")
    List<ChatChannelPostDocument> findAuthorUnpublishedPosts(
            UUID channelId, UUID authorAccountId, Collection<ChatChannelPostStatus> statuses);

    @Query(
            value = "{ 'channelId': ?0, 'deletedAt': null, 'publicationStatus': 'ACTION_REQUIRED' }",
            sort = "{ 'scheduledAt': 1, 'createdAt': -1 }")
    List<ChatChannelPostDocument> findChannelActionRequiredPosts(UUID channelId);
}
