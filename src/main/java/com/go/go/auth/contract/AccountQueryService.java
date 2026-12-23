package com.go.go.auth.contract;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface AccountQueryService {

    boolean isAccountEnabled(UUID accountId);

    Optional<AccountSummary> findEnabledAccount(UUID accountId);

    Map<UUID, AccountSummary> findAccountSummariesByIds(Collection<UUID> accountIds);

    List<AccountSummary> searchEnabledAccounts(String query, UUID excludeAccountId, int limit);

    record AccountSummary(
            UUID accountId,
            String displayName,
            String email,
            String avatarUrl,
            boolean enabled) {
    }
}
