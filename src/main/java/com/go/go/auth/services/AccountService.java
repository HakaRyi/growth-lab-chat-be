package com.go.go.auth.services;

import com.go.go.auth.dtos.AccountDto;

public interface AccountService {
    com.go.go.auth.dtos.ProfileResponse getMyProfile(java.util.UUID accountId);
    com.go.go.auth.dtos.ProfileResponse updateMyProfile(java.util.UUID accountId, com.go.go.auth.dtos.ProfileUpdateRequest request);

    AccountDto createAccount(AccountDto accountDto);

    AccountDto getAccountById(String id);

    AccountDto updateAccount(AccountDto accountDto);

    void deleteAccount(String id);

    boolean isAccountExist(String accountId);

    boolean isAccountExistByEmail(String email);

    Iterable<com.go.go.auth.dtos.AccountDto> getAllAccounts();
}
