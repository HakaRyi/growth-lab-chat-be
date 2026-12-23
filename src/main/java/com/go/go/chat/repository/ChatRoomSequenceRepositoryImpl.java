package com.go.go.chat.repository;

import static org.springframework.data.mongodb.core.FindAndModifyOptions.options;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomCounterDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatMemberStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

/**
 * {@link MongoTemplate}-backed implementation of {@link ChatRoomSequenceRepository}.
 */
@Repository
@RequiredArgsConstructor
public class ChatRoomSequenceRepositoryImpl implements ChatRoomSequenceRepository {

    private final MongoTemplate mongoTemplate;

    @Override
    public long nextSequence(UUID roomId) {
        if (roomId == null) {
            throw new IllegalArgumentException("roomId is required");
        }
        ChatRoomCounterDocument counter = mongoTemplate.findAndModify(
                query(where("_id").is(roomId)),
                new Update().inc("lastSeq", 1L),
                options().returnNew(true).upsert(true),
                ChatRoomCounterDocument.class);
        if (counter == null) {
            throw new IllegalStateException("Failed to allocate sequence for room " + roomId);
        }
        return counter.getLastSeq();
    }

    @Override
    public void advanceRoomLastSeq(UUID roomId, long seq, Instant updatedAt) {
        if (roomId == null) {
            throw new IllegalArgumentException("roomId is required");
        }
        Update update = new Update().max("lastSeq", seq);
        if (updatedAt != null) {
            update.max("updatedAt", updatedAt);
        }
        mongoTemplate.updateFirst(query(where("_id").is(roomId)), update, ChatRoomDocument.class);
    }

    @Override
    public Optional<ChatRoomMemberDocument> advanceMemberLastReadSeq(UUID roomId, UUID accountId, long targetSeq) {
        if (roomId == null || accountId == null) {
            throw new IllegalArgumentException("roomId and accountId are required");
        }
        ChatRoomMemberDocument updated = mongoTemplate.findAndModify(
                query(where("roomId")
                        .is(roomId)
                        .and("accountId")
                        .is(accountId)
                        .and("status")
                        .is(ChatMemberStatus.ACTIVE)),
                new Update().max("lastReadSeq", Math.max(0L, targetSeq)),
                options().returnNew(true),
                ChatRoomMemberDocument.class);
        return Optional.ofNullable(updated);
    }

    @Override
    public void recordLastActivityForSeq(UUID roomId, long seq, ChatRoomDocument.LastActivity activity) {
        if (roomId == null || activity == null) {
            return;
        }
        mongoTemplate.updateFirst(
                query(where("_id").is(roomId).and("lastSeq").lte(seq)),
                new Update().set("lastActivity", activity),
                ChatRoomDocument.class);
    }

    @Override
    public void updateLastActivityFields(UUID roomId, UUID sourceId, String resolvedKind, String previewText) {
        if (roomId == null || sourceId == null) {
            return;
        }
        mongoTemplate.updateFirst(
                query(where("_id").is(roomId).and("lastActivity.sourceId").is(sourceId)),
                new Update()
                        .set("lastActivity.kind", resolvedKind)
                        .set("lastActivity.previewText", previewText),
                ChatRoomDocument.class);
    }

    @Override
    public void hideMessageForAccount(UUID roomId, UUID messageId, UUID callerAccountId) {
        if (roomId == null || messageId == null || callerAccountId == null) {
            throw new IllegalArgumentException("roomId, messageId, and callerAccountId are required");
        }
        mongoTemplate.updateFirst(
                query(where("_id").is(messageId).and("roomId").is(roomId)),
                new Update().addToSet("hiddenByAccountIds", callerAccountId),
                ChatMessageDocument.class);
    }

    @Override
    public Set<UUID> findHiddenMessageIds(Collection<UUID> messageIds, UUID callerAccountId) {
        if (messageIds == null || messageIds.isEmpty() || callerAccountId == null) {
            return Set.of();
        }
        Query hiddenQuery = query(where("_id").in(messageIds).and("hiddenByAccountIds").is(callerAccountId));
        hiddenQuery.fields().include("_id");
        return mongoTemplate.find(hiddenQuery, ChatMessageDocument.class).stream()
                .map(ChatMessageDocument::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    @Override
    public Optional<ChatMessageDocument> findLatestVisibleMessage(
            UUID roomId, Long visibleFromSeq, UUID callerAccountId) {
        if (roomId == null) {
            return Optional.empty();
        }
        Criteria criteria = where("roomId")
                .is(roomId)
                .and("hiddenByAccountIds")
                .ne(callerAccountId)
                .and("systemEventType")
                .is(null);
        if (visibleFromSeq != null && visibleFromSeq > 0L) {
            criteria = criteria.and("seq").gt(visibleFromSeq);
        }
        Query latestVisibleQuery = query(criteria).with(Sort.by(Sort.Order.desc("seq"))).limit(1);
        return Optional.ofNullable(mongoTemplate.findOne(latestVisibleQuery, ChatMessageDocument.class));
    }

    @Override
    public java.util.List<ChatMessageDocument> searchFilteredVisibleMessages(
            UUID roomId,
            long visibleFromSeq,
            String escapedRegex,
            UUID senderAccountId,
            Instant from,
            Instant to,
            UUID callerAccountId,
            int limit) {
        if (roomId == null || limit <= 0) {
            return java.util.List.of();
        }
        Criteria criteria = where("roomId")
                .is(roomId)
                .and("revokedAt")
                .is(null)
                .and("hiddenByAccountIds")
                .ne(callerAccountId)
                .and("systemEventType")
                .is(null);
        if (visibleFromSeq > 0L) {
            criteria = criteria.and("seq").gt(visibleFromSeq);
        }
        if (escapedRegex != null && !escapedRegex.isBlank()) {
            criteria = criteria.and("content").regex(escapedRegex, "i");
        }
        if (senderAccountId != null) {
            criteria = criteria.and("senderAccountId").is(senderAccountId);
        }
        if (from != null && to != null) {
            criteria = criteria.and("createdAt").gte(from).lte(to);
        } else if (from != null) {
            criteria = criteria.and("createdAt").gte(from);
        } else if (to != null) {
            criteria = criteria.and("createdAt").lte(to);
        }
        Query searchQuery = query(criteria).with(Sort.by(Sort.Order.desc("seq"))).limit(limit);
        return mongoTemplate.find(searchQuery, ChatMessageDocument.class);
    }
}
