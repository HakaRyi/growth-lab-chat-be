package com.go.go.standalone;

import com.go.go.auth.contract.AccountQueryService;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class StandaloneAccountQueryService implements AccountQueryService {

    private final StandaloneDirectoryStore directoryStore;

    @Override
    public boolean isAccountEnabled(UUID accountId) {
        return directoryStore.isAccountEnabled(accountId);
    }

    @Override
    public Optional<AccountSummary> findEnabledAccount(UUID accountId) {
        return directoryStore.findEnabledAccount(accountId);
    }

    @Override
    public Map<UUID, AccountSummary> findAccountSummariesByIds(Collection<UUID> accountIds) {
        return directoryStore.findAccountSummariesByIds(accountIds);
    }

    @Override
    public List<AccountSummary> searchEnabledAccounts(String query, UUID excludeAccountId, int limit) {
        return directoryStore.searchEnabledAccounts(query, excludeAccountId, limit);
    }
}
