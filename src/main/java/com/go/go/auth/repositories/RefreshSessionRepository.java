package com.go.go.auth.repositories;

import com.go.go.auth.entities.RefreshSession;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefreshSessionRepository extends JpaRepository<RefreshSession, UUID> {
    Optional<RefreshSession> findByTokenHash(String tokenHash);
    java.util.List<RefreshSession> findByAccountAccountIdOrderByIssuedAtDesc(UUID accountId);
    Optional<RefreshSession> findByIdAndAccountAccountId(UUID id, UUID accountId);

    @Modifying
    @Query("update RefreshSession s set s.revokedAt = :revokedAt where s.account.accountId = :accountId and s.revokedAt is null")
    int revokeActiveByAccountId(@Param("accountId") UUID accountId, @Param("revokedAt") Instant revokedAt);
}
