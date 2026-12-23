package com.go.go.chat.config;

import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Registers outbox properties and an opt-in MongoDB Replica Set transaction runner without
 * exposing a second {@code PlatformTransactionManager} bean that could collide with JPA {@code @Transactional}.
 */
@Configuration
@EnableConfigurationProperties({ChatOutboxProperties.class, ChatChannelScheduleProperties.class})
public class ChatOutboxConfig {

    @Bean
    @ConditionalOnProperty(prefix = "app.chat.outbox", name = "transactions-enabled", havingValue = "true")
    public ChatMongoTransactionRunner chatMongoTransactionRunner(MongoDatabaseFactory mongoDatabaseFactory) {
        TransactionTemplate transactionTemplate =
                new TransactionTemplate(new MongoTransactionManager(mongoDatabaseFactory));
        return new ChatMongoTransactionRunner(transactionTemplate);
    }

    /** Executes MongoDB Replica Set multi-document operations inside an ACID transaction. */
    public static class ChatMongoTransactionRunner {

        private final TransactionTemplate transactionTemplate;

        public ChatMongoTransactionRunner(TransactionTemplate transactionTemplate) {
            this.transactionTemplate = transactionTemplate;
        }

        public <T> T runInTransaction(Supplier<T> action) {
            return transactionTemplate.execute(status -> action.get());
        }
    }
}
