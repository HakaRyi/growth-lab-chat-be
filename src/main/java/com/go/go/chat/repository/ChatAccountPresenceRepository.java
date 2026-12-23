package com.go.go.chat.repository;

import com.go.go.chat.entities.ChatAccountPresenceDocument;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Spring Data MongoDB repository for {@code chat_account_presence}. */
public interface ChatAccountPresenceRepository extends MongoRepository<ChatAccountPresenceDocument, UUID> {

    List<ChatAccountPresenceDocument> findAllByAccountIdIn(Collection<UUID> accountIds);
}
