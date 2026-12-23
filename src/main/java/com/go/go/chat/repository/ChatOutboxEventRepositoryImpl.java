package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatOutboxEventDocument;
import com.go.go.chat.enums.ChatOutboxStatus;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

/** Atomic MongoDB {@code findAndModify} claim implementation for {@code outbox_events}. */
@RequiredArgsConstructor
public class ChatOutboxEventRepositoryImpl implements ChatOutboxEventRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public Optional<ChatOutboxEventDocument> claimNextReadyEvent(Instant now, Instant leaseUntil) {
        Criteria duePending = Criteria.where("status").is(ChatOutboxStatus.PENDING).and("nextAttemptAt").lte(now);
        Criteria expiredProcessing =
                Criteria.where("status").is(ChatOutboxStatus.PROCESSING).and("leaseExpiresAt").lte(now);

        Query query = new Query(new Criteria().orOperator(duePending, expiredProcessing))
                .with(Sort.by(Direction.ASC, "nextAttemptAt", "createdAt"));

        Update update = new Update()
                .set("status", ChatOutboxStatus.PROCESSING)
                .set("leaseExpiresAt", leaseUntil);

        ChatOutboxEventDocument claimed = mongoTemplate.findAndModify(
                query,
                update,
                FindAndModifyOptions.options().returnNew(true),
                ChatOutboxEventDocument.class);
        return Optional.ofNullable(claimed);
    }
}
