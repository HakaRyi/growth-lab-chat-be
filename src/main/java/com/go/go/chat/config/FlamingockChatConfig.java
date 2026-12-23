package com.go.go.chat.config;

import io.flamingock.api.annotations.EnableFlamingock;
import io.flamingock.api.annotations.Stage;
import io.flamingock.internal.core.external.store.CommunityAuditStore;
import io.flamingock.store.mongodb.sync.MongoDBSyncAuditStore;
import io.flamingock.targetsystem.mongodb.springdata.MongoDBSpringDataTargetSystem;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Configures Flamingock for incremental MongoDB schema & index migrations in the Chat module,
 * complementing {@link ChatMongoIndexInitializer} for newly added fields and collections.
 */
@Configuration
@ConditionalOnProperty(name = "flamingock.enabled", havingValue = "true")
@EnableFlamingock(stages = @Stage(name = "chat-mongodb", location = "com.go.go.chat.migration"))
public class FlamingockChatConfig {

    @Bean
    public MongoDBSpringDataTargetSystem chatMongoTargetSystem(MongoTemplate mongoTemplate) {
        return new MongoDBSpringDataTargetSystem("chat-mongodb", mongoTemplate);
    }

    @Bean
    public CommunityAuditStore chatMongoAuditStore(MongoDBSpringDataTargetSystem chatMongoTargetSystem) {
        return MongoDBSyncAuditStore.from(chatMongoTargetSystem);
    }
}
