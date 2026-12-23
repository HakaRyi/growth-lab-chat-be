package com.go.go.chat.migration;

import com.go.go.chat.config.ChatMongoSchemaDefinitions;
import io.flamingock.api.annotations.Apply;
import io.flamingock.api.annotations.Change;
import io.flamingock.api.annotations.TargetSystem;
import java.time.Duration;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.index.IndexOperations;

/**
 * Configures optional MongoDB TTL retention indexes on {@code chat_messages.createdAt} and
 * {@code chat_channel_posts.createdAt} when {@code app.chat.retention.ttl-enabled=true}
 * ({@code GO_CHAT_RETENTION_TTL_ENABLED=true}). Disabled by default in dev/test to avoid
 * deleting historical records unexpectedly.
 */
@Slf4j
@Change(id = "chat-008-configure-retention-ttl", author = "luan", transactional = false)
@TargetSystem(id = "chat-mongodb")
public class _0008__ConfigureRetentionTtlChange {

    public static final String IDX_MESSAGES_RETENTION_TTL = "ix_chat_messages_retention_ttl";
    public static final String IDX_CHANNEL_POSTS_RETENTION_TTL = "ix_chat_channel_posts_retention_ttl";
    public static final String PROP_TTL_ENABLED = "app.chat.retention.ttl-enabled";
    public static final String PROP_RETENTION_DAYS = "app.chat.retention.days";
    public static final long DEFAULT_RETENTION_DAYS = 365L;
    private static final long SECONDS_PER_DAY = 86_400L;

    @Apply
    public void apply(MongoTemplate mongoTemplate, Environment environment) {
        boolean ttlEnabled = environment != null
                && Boolean.parseBoolean(environment.getProperty(PROP_TTL_ENABLED, "false"));
        if (!ttlEnabled) {
            log.info("Chat MongoDB TTL retention is disabled ({}=false); skipping TTL index creation", PROP_TTL_ENABLED);
            return;
        }

        long retentionDays = resolveRetentionDays(environment);
        long expireAfterSeconds = Math.multiplyExact(retentionDays, SECONDS_PER_DAY);
        ensureTtlIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_MESSAGES,
                IDX_MESSAGES_RETENTION_TTL,
                expireAfterSeconds);
        ensureTtlIndex(
                mongoTemplate,
                ChatMongoSchemaDefinitions.COLLECTION_CHANNEL_POSTS,
                IDX_CHANNEL_POSTS_RETENTION_TTL,
                expireAfterSeconds);
    }

    private long resolveRetentionDays(Environment environment) {
        String raw = environment.getProperty(PROP_RETENTION_DAYS);
        if (raw == null || raw.isBlank()) {
            return DEFAULT_RETENTION_DAYS;
        }
        try {
            long parsed = Long.parseLong(raw.trim());
            if (parsed < 1L) {
                throw new IllegalArgumentException(PROP_RETENTION_DAYS + " must be >= 1, got: " + parsed);
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid " + PROP_RETENTION_DAYS + " value: " + raw, ex);
        }
    }

    private void ensureTtlIndex(
            MongoTemplate mongoTemplate,
            String collectionName,
            String indexName,
            long expireAfterSeconds) {
        if (!mongoTemplate.collectionExists(collectionName)) {
            log.warn("Skipping TTL index {} because collection {} does not exist", indexName, collectionName);
            return;
        }

        IndexOperations indexOps = mongoTemplate.indexOps(collectionName);
        Duration targetTtl = Duration.ofSeconds(expireAfterSeconds);
        Optional<IndexInfo> existingOpt = indexOps.getIndexInfo().stream()
                .filter(info -> indexName.equals(info.getName()))
                .findFirst();

        if (existingOpt.isPresent()) {
            Optional<Duration> currentTtl = existingOpt.get().getExpireAfter();
            if (currentTtl.isPresent() && currentTtl.get().equals(targetTtl)) {
                log.info("TTL index {} on {} already matches {}s", indexName, collectionName, expireAfterSeconds);
                return;
            }
            Document collMod = new Document("collMod", collectionName)
                    .append("index", new Document("name", indexName).append("expireAfterSeconds", expireAfterSeconds));
            mongoTemplate.executeCommand(collMod);
            log.info("Updated TTL index {} on {} to {}s via collMod", indexName, collectionName, expireAfterSeconds);
            return;
        }

        indexOps.createIndex(new Index()
                .named(indexName)
                .on("createdAt", Direction.ASC)
                .expire(targetTtl));
        log.info("Created TTL index {} on {} ({}s)", indexName, collectionName, expireAfterSeconds);
    }
}
