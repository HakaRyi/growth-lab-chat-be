package com.go.go.auth.repositories;

import com.go.go.auth.entities.MfaRecoveryCode;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MfaRecoveryCodeRepository extends JpaRepository<MfaRecoveryCode, UUID> {
  Optional<MfaRecoveryCode> findByAccountAccountIdAndCodeHashAndUsedAtIsNull(
      UUID accountId, String codeHash);

  List<MfaRecoveryCode> findByAccountAccountIdAndUsedAtIsNull(UUID accountId);

  void deleteByAccountAccountId(UUID accountId);
}
