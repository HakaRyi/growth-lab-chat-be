package com.go.go.chat.repository;

import com.go.go.chat.entities.ProcessedEventDocument;
import java.util.UUID;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ProcessedEventRepository extends MongoRepository<ProcessedEventDocument, UUID> {

    boolean existsByEventIdAndConsumerGroup(String eventId, String consumerGroup);
}
