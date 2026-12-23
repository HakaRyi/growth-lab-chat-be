package com.go.go.auth.repositories;

import com.go.go.auth.entities.PersonalAccessTokenEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PersonalAccessTokenRepository extends JpaRepository<PersonalAccessTokenEntity, UUID> {

    @EntityGraph(attributePaths = "account")
    Optional<PersonalAccessTokenEntity> findByTokenHash(String tokenHash);

    List<PersonalAccessTokenEntity> findByAccountAccountIdOrderByCreatedAtDesc(UUID accountId);

    Optional<PersonalAccessTokenEntity> findByIdAndAccountAccountId(UUID tokenId, UUID accountId);

    @Modifying
    @Query("""
            UPDATE PersonalAccessTokenEntity token
            SET token.lastUsedAt = :usedAt
            WHERE token.id = :tokenId
              AND (token.lastUsedAt IS NULL OR token.lastUsedAt < :refreshBefore)
            """)
    int touchLastUsedAtIfStale(
            @Param("tokenId") UUID tokenId,
            @Param("usedAt") Instant usedAt,
            @Param("refreshBefore") Instant refreshBefore);
}
