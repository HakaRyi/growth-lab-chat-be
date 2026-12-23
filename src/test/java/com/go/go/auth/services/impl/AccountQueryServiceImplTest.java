package com.go.go.auth.services.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.auth.entities.Account;
import com.go.go.auth.repositories.AccountRepository;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AccountQueryServiceImplTest {

    @Mock
    private AccountRepository accountRepository;

    @InjectMocks
    private AccountQueryServiceImpl service;

    @Test
    void isAccountEnabledChecksPresenceAndEnabledFlag() {
        UUID enabledId = UUID.randomUUID();
        UUID disabledId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();

        when(accountRepository.findById(enabledId)).thenReturn(Optional.of(account(enabledId, "Alice", true)));
        when(accountRepository.findById(disabledId)).thenReturn(Optional.of(account(disabledId, "Bob", false)));
        when(accountRepository.findById(missingId)).thenReturn(Optional.empty());

        assertThat(service.isAccountEnabled(null)).isFalse();
        assertThat(service.isAccountEnabled(enabledId)).isTrue();
        assertThat(service.isAccountEnabled(disabledId)).isFalse();
        assertThat(service.isAccountEnabled(missingId)).isFalse();
    }

    @Test
    void findEnabledAccountFiltersOutDisabledAccounts() {
        UUID enabledId = UUID.randomUUID();
        UUID disabledId = UUID.randomUUID();

        when(accountRepository.findById(enabledId)).thenReturn(Optional.of(account(enabledId, "Alice", true)));
        when(accountRepository.findById(disabledId)).thenReturn(Optional.of(account(disabledId, "Bob", false)));

        assertThat(service.findEnabledAccount(null)).isEmpty();
        assertThat(service.findEnabledAccount(disabledId)).isEmpty();
        assertThat(service.findEnabledAccount(enabledId))
                .contains(new AccountSummary(enabledId, "Alice", "alice@example.com", null, true));
    }

    @Test
    void findAccountSummariesByIdsFiltersNullsAndReturnsBothEnabledAndDisabled() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();

        assertThat(service.findAccountSummariesByIds(null)).isEmpty();
        assertThat(service.findAccountSummariesByIds(List.of())).isEmpty();
        assertThat(service.findAccountSummariesByIds(Arrays.asList(null, null))).isEmpty();
        verifyNoInteractions(accountRepository);

        when(accountRepository.findAllById(List.of(id1, id2)))
                .thenReturn(List.of(account(id1, "Alice", true), account(id2, "Bob", false)));

        Map<UUID, AccountSummary> result = service.findAccountSummariesByIds(Arrays.asList(id1, null, id2, id1));

        verify(accountRepository).findAllById(List.of(id1, id2));
        assertThat(result).containsOnlyKeys(id1, id2);
        assertThat(result.get(id1).enabled()).isTrue();
        assertThat(result.get(id2).enabled()).isFalse();
    }

    private static Account account(UUID id, String displayName, boolean enabled) {
        Account account = new Account();
        account.setAccountId(id);
        account.setDisplayName(displayName);
        account.setEmail(displayName.toLowerCase() + "@example.com");
        account.setEnable(enabled);
        return account;
    }
}
