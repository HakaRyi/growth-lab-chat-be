package com.go.go.auth.services.impl;

import com.go.go.auth.contract.AccountQueryService;
import com.go.go.auth.entities.Account;
import com.go.go.auth.repositories.AccountRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only implementation of {@link AccountQueryService} for cross-module consumers (e.g., Chat).
 * Isolated from {@link AccountServiceImpl} so existing account service logic remains untouched.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AccountQueryServiceImpl implements AccountQueryService {

    private final AccountRepository accountRepository;

    @Override
    public boolean isAccountEnabled(UUID accountId) {
        if (accountId == null) {
            return false;
        }
        return accountRepository.findById(accountId)
                .map(Account::isEnable)
                .orElse(false);
    }

    @Override
    public Optional<AccountSummary> findEnabledAccount(UUID accountId) {
        if (accountId == null) {
            return Optional.empty();
        }
        return accountRepository.findById(accountId)
                .filter(Account::isEnable)
                .map(this::toSummary);
    }

    @Override
    public Map<UUID, AccountSummary> findAccountSummariesByIds(Collection<UUID> accountIds) {
        if (accountIds == null || accountIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> validIds = accountIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (validIds.isEmpty()) {
            return Map.of();
        }
        return accountRepository.findAllById(validIds).stream()
                .map(this::toSummary)
                .collect(Collectors.toMap(AccountSummary::accountId, Function.identity(), (a, b) -> a));
    }

    @Override
    public List<AccountSummary> searchEnabledAccounts(String query, UUID excludeAccountId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 20));
        PageRequest pageable = PageRequest.of(0, safeLimit + 1, Sort.by("displayName").ascending());
        List<Account> matches = (query == null || query.isBlank())
                ? accountRepository.findByEnableTrueOrderByDisplayNameAsc(pageable)
                : accountRepository.searchCandidates(query.trim(), pageable);
        return matches.stream()
                .filter(account -> !account.getAccountId().equals(excludeAccountId))
                .limit(safeLimit)
                .map(this::toSummary)
                .toList();
    }

    private AccountSummary toSummary(Account account) {
        return new AccountSummary(
                account.getAccountId(),
                account.getDisplayName(),
                account.getEmail(),
                account.getAvatarUrl(),
                account.isEnable());
    }
}
