package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatChannelPostDocument;
import com.go.go.chat.enums.ChatChannelPostStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

/** Atomic MongoDB {@code findAndModify} claim implementation for scheduled Channel posts. */
@RequiredArgsConstructor
public class ChatChannelPostRepositoryImpl implements ChatChannelPostRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public Optional<ChatChannelPostDocument> claimNextDueScheduledPost(Instant now, Instant leaseUntil) {
        Criteria initialDue = new Criteria().andOperator(
                Criteria.where("nextPublishAttemptAt").is(null),
                Criteria.where("scheduledAt").lte(now));
        Criteria retryDue = Criteria.where("nextPublishAttemptAt").lte(now);
        Criteria scheduledDue = new Criteria().andOperator(
                Criteria.where("publicationStatus").is(ChatChannelPostStatus.SCHEDULED),
                new Criteria().orOperator(initialDue, retryDue));
        Criteria expiredLease = Criteria.where("publicationStatus")
                .is(ChatChannelPostStatus.PUBLISHING)
                .and("publishLeaseExpiresAt")
                .lte(now);

        Query query = new Query(new Criteria().andOperator(
                        Criteria.where("deletedAt").is(null),
                        new Criteria().orOperator(scheduledDue, expiredLease)))
                .with(Sort.by(Direction.ASC, "scheduledAt", "createdAt"));

        Update update = new Update()
                .set("publicationStatus", ChatChannelPostStatus.PUBLISHING)
                .set("publishLeaseExpiresAt", leaseUntil);

        ChatChannelPostDocument claimed = mongoTemplate.findAndModify(
                query,
                update,
                FindAndModifyOptions.options().returnNew(true),
                ChatChannelPostDocument.class);
        return Optional.ofNullable(claimed);
    }

    @Override
    public Optional<ChatChannelPostDocument> claimPostForManualPublish(
            UUID channelId, UUID postId, UUID authorAccountId, Instant leaseUntil) {
        Query query = new Query(new Criteria().andOperator(
                Criteria.where("_id").is(postId),
                Criteria.where("channelId").is(channelId),
                Criteria.where("authorAccountId").is(authorAccountId),
                Criteria.where("deletedAt").is(null),
                Criteria.where("publicationStatus")
                        .in(List.of(
                                ChatChannelPostStatus.DRAFT,
                                ChatChannelPostStatus.SCHEDULED,
                                ChatChannelPostStatus.PUBLISH_FAILED))));

        Update update = new Update()
                .set("publicationStatus", ChatChannelPostStatus.PUBLISHING)
                .set("publishLeaseExpiresAt", leaseUntil);

        ChatChannelPostDocument claimed = mongoTemplate.findAndModify(
                query,
                update,
                FindAndModifyOptions.options().returnNew(true),
                ChatChannelPostDocument.class);
        return Optional.ofNullable(claimed);
    }
}
