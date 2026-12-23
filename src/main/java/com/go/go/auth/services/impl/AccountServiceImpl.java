package com.go.go.auth.services.impl;

import com.go.go.auth.dtos.AccountDto;
import com.go.go.auth.dtos.ProfileResponse;
import com.go.go.auth.dtos.ProfileUpdateRequest;
import com.go.go.auth.entities.Account;
import com.go.go.auth.entities.Provider;
import com.go.go.auth.helpers.AccountHelper;
import com.go.go.auth.repositories.AccountRepository;
import com.go.go.auth.services.AccountService;
import com.go.go.exception.ResourceNotFoundException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AccountServiceImpl implements AccountService {

  private final AccountRepository accountRepository;
  private final ModelMapper modelMapper;
  private final PasswordEncoder passwordEncoder;

  @Override
  public ProfileResponse getMyProfile(UUID accountId) {
    return toProfile(
        accountRepository
            .findById(accountId)
            .orElseThrow(() -> new ResourceNotFoundException("Account not found")));
  }

  @Override
  public ProfileResponse updateMyProfile(UUID accountId, ProfileUpdateRequest request) {
    Account account =
        accountRepository
            .findById(accountId)
            .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
    if (request.getDisplayName() != null) account.setDisplayName(request.getDisplayName().trim());
    if (request.getAvatarUrl() != null)
      account.setAvatarUrl(request.getAvatarUrl().isBlank() ? null : request.getAvatarUrl().trim());
    account.setUpdatedAt(java.time.Instant.now());
    return toProfile(accountRepository.save(account));
  }

  private ProfileResponse toProfile(Account account) {
    return new ProfileResponse(
        account.getAccountId(),
        account.getEmail(),
        account.getDisplayName(),
        account.getAvatarUrl(),
        account.isEnable(),
        account.isEmailVerified(),
        account.getProvider(),
        account.isMfaEnabled());
  }

  @Override
  public AccountDto createAccount(AccountDto accountDto) {
    if (accountDto.getEmail() == null || accountDto.getEmail().isBlank()) {
      throw new IllegalArgumentException("Địa chỉ email là bắt buộc!");
    }

    if (accountRepository.existsByEmailIgnoreCase(accountDto.getEmail())) {
      throw new IllegalArgumentException("Địa chỉ email này đã được sử dụng!");
    }

    Account account = modelMapper.map(accountDto, Account.class);
    account.setEmail(account.getEmail().trim().toLowerCase());
    if (account.getPassword() != null && !account.getPassword().isBlank()) {
      account.setPassword(passwordEncoder.encode(account.getPassword()));
    }
    account.setCreatedAt(java.time.Instant.now());
    account.setUpdatedAt(java.time.Instant.now());
    account.setProvider(
        accountDto.getProvider() != null ? accountDto.getProvider() : Provider.SELF);

    Account savedAccount = accountRepository.save(account);
    return modelMapper.map(savedAccount, AccountDto.class);
  }

  @Override
  public AccountDto getAccountById(String id) {
    Account account =
        accountRepository
            .findById(AccountHelper.parseUUID(id))
            .orElseThrow(
                () ->
                    new ResourceNotFoundException(
                        "Không tìm thấy tài khoản với địa chỉ email này!"));
    return modelMapper.map(account, AccountDto.class);
  }

  @Override
  public AccountDto updateAccount(AccountDto accountDto) {
    Account existingAccount =
        accountRepository
            .findById(accountDto.getAccountId())
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản này!"));
    existingAccount.setEmail(accountDto.getEmail());
    existingAccount.setDisplayName(accountDto.getDisplayName());
    existingAccount.setPassword(accountDto.getPassword());
    existingAccount.setAvatarUrl(accountDto.getAvatarUrl());
    existingAccount.setEnable(accountDto.isEnable());
    existingAccount.setEmailVerified(accountDto.isEmailVerified());
    existingAccount.setProvider(accountDto.getProvider());

    // Save the account in db
    Account updatedAccount = accountRepository.save(existingAccount);
    return modelMapper.map(updatedAccount, AccountDto.class);
  }

  @Override
  public void deleteAccount(String id) {
    UUID aId = AccountHelper.parseUUID(id);
    Account account =
        accountRepository
            .findById(aId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản này!"));
    accountRepository.delete(account);
  }

  @Override
  public boolean isAccountExist(String accountId) {
    Account account = accountRepository.findById(AccountHelper.parseUUID(accountId)).orElse(null);
    return account != null ? true : false;
  }

  @Override
  public boolean isAccountExistByEmail(String email) {
    Account account = accountRepository.findByEmailIgnoreCase(email).orElse(null);
    return account != null ? true : false;
  }

  @Override
  public Iterable<com.go.go.auth.dtos.AccountDto> getAllAccounts() {
    return accountRepository.findAll().stream()
        .map(user -> modelMapper.map(user, AccountDto.class))
        .toList();
  }
}
