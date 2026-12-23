package com.go.go.auth.services.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.go.go.auth.entities.Account;
import com.go.go.auth.entities.RefreshSession;
import com.go.go.auth.repositories.AccountRepository;
import com.go.go.auth.repositories.RefreshSessionRepository;
import io.jsonwebtoken.JwtException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AccessTokenAuthenticatorImplTest {

    @Mock
    private JwtTokenService jwtTokenService;

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private RefreshSessionRepository refreshSessionRepository;

    @InjectMocks
    private AccessTokenAuthenticatorImpl authenticator;

    @Test
    void returnsAccountIdWhenAllEightChecksPassWithCaseInsensitiveBearerPrefix() {
        UUID accountId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Account account = enabledAccount(accountId, 3);
        RefreshSession session = validSession(sessionId, account);

        when(jwtTokenService.accountId("valid.jwt", "access")).thenReturn(accountId);
        when(jwtTokenService.sessionId("valid.jwt", "access")).thenReturn(sessionId);
        when(jwtTokenService.tokenVersion("valid.jwt", "access")).thenReturn(3L);
        when(accountRepository.findById(accountId)).thenReturn(Optional.of(account));
        when(refreshSessionRepository.findById(sessionId)).thenReturn(Optional.of(session));

        assertThat(authenticator.authenticateAccessToken("bearer valid.jwt")).contains(accountId);
    }

    @Test
    void returnsEmptyWhenTokenIsNullOrBlank() {
        assertThat(authenticator.authenticateAccessToken(null)).isEmpty();
        assertThat(authenticator.authenticateAccessToken("   ")).isEmpty();
        assertThat(authenticator.authenticateAccessToken("Bearer   ")).isEmpty();
        verifyNoInteractions(jwtTokenService, accountRepository, refreshSessionRepository);
    }

    @Test
    void returnsEmptyWhenSidClaimMissingCausesNullPointerException() {
        UUID accountId = UUID.randomUUID();
        when(jwtTokenService.accountId("no-sid.jwt", "access")).thenReturn(accountId);
        when(jwtTokenService.sessionId("no-sid.jwt", "access")).thenThrow(new NullPointerException("sid is null"));

        assertThat(authenticator.authenticateAccessToken("Bearer no-sid.jwt")).isEmpty();
    }

    @Test
    void returnsEmptyWhenJwtIsInvalid() {
        when(jwtTokenService.accountId("bad.jwt", "access")).thenThrow(new JwtException("invalid signature"));

        assertThat(authenticator.authenticateAccessToken("Bearer bad.jwt")).isEmpty();
    }

    @Test
    void returnsEmptyWhenAccountIsDisabledOrTokenVersionMismatch() {
        UUID accountId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        Account disabled = enabledAccount(accountId, 1);
        disabled.setEnable(false);
        when(jwtTokenService.accountId("t1", "access")).thenReturn(accountId);
        when(jwtTokenService.sessionId("t1", "access")).thenReturn(sessionId);
        when(accountRepository.findById(accountId)).thenReturn(Optional.of(disabled));
        when(refreshSessionRepository.findById(sessionId)).thenReturn(Optional.of(validSession(sessionId, disabled)));
        assertThat(authenticator.authenticateAccessToken("Bearer t1")).isEmpty();

        Account unverified = enabledAccount(accountId, 1);
        unverified.setEmailVerified(false);
        when(accountRepository.findById(accountId)).thenReturn(Optional.of(unverified));
        when(refreshSessionRepository.findById(sessionId)).thenReturn(Optional.of(validSession(sessionId, unverified)));
        when(jwtTokenService.tokenVersion("t1", "access")).thenReturn(1L);
        assertThat(authenticator.authenticateAccessToken("Bearer t1")).contains(accountId);

        Account versionMismatch = enabledAccount(accountId, 2);
        when(accountRepository.findById(accountId)).thenReturn(Optional.of(versionMismatch));
        when(refreshSessionRepository.findById(sessionId)).thenReturn(Optional.of(validSession(sessionId, versionMismatch)));
        when(jwtTokenService.tokenVersion("t1", "access")).thenReturn(1L);
        assertThat(authenticator.authenticateAccessToken("Bearer t1")).isEmpty();
    }

    @Test
    void returnsEmptyWhenSessionIsExpiredRevokedOrBelongsToAnotherAccount() {
        UUID accountId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Account account = enabledAccount(accountId, 1);

        when(jwtTokenService.accountId("t2", "access")).thenReturn(accountId);
        when(jwtTokenService.sessionId("t2", "access")).thenReturn(sessionId);
        when(accountRepository.findById(accountId)).thenReturn(Optional.of(account));

        RefreshSession expired = validSession(sessionId, account);
        expired.setExpiresAt(Instant.now().minusSeconds(60));
        when(refreshSessionRepository.findById(sessionId)).thenReturn(Optional.of(expired));
        assertThat(authenticator.authenticateAccessToken("Bearer t2")).isEmpty();

        RefreshSession revoked = validSession(sessionId, account);
        revoked.setRevokedAt(Instant.now().minusSeconds(10));
        when(refreshSessionRepository.findById(sessionId)).thenReturn(Optional.of(revoked));
        assertThat(authenticator.authenticateAccessToken("Bearer t2")).isEmpty();

        RefreshSession otherOwner = validSession(sessionId, enabledAccount(UUID.randomUUID(), 1));
        when(refreshSessionRepository.findById(sessionId)).thenReturn(Optional.of(otherOwner));
        assertThat(authenticator.authenticateAccessToken("Bearer t2")).isEmpty();
    }

    private static Account enabledAccount(UUID accountId, int tokenVersion) {
        Account account = new Account();
        account.setAccountId(accountId);
        account.setEnable(true);
        account.setEmailVerified(true);
        account.setTokenVersion(tokenVersion);
        return account;
    }

    private static RefreshSession validSession(UUID sessionId, Account account) {
        RefreshSession session = new RefreshSession();
        session.setId(sessionId);
        session.setAccount(account);
        session.setExpiresAt(Instant.now().plusSeconds(3600));
        session.setRevokedAt(null);
        return session;
    }
}
