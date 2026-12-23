package com.go.go.auth.services.impl;

import com.go.go.auth.contract.AccessTokenAuthenticator;
import com.go.go.auth.entities.Account;
import com.go.go.auth.repositories.AccountRepository;
import com.go.go.auth.repositories.RefreshSessionRepository;
import io.jsonwebtoken.JwtException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AccessTokenAuthenticatorImpl implements AccessTokenAuthenticator {

    private final JwtTokenService jwtTokenService;
    private final AccountRepository accountRepository;
    private final RefreshSessionRepository refreshSessionRepository;

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> authenticateAccessToken(String rawBearerToken) {
        if (rawBearerToken == null || rawBearerToken.isBlank()) {
            return Optional.empty();
        }
        String trimmed = rawBearerToken.trim();
        String token = trimmed.regionMatches(true, 0, "Bearer ", 0, 7)
                ? trimmed.substring(7).trim()
                : (trimmed.equalsIgnoreCase("Bearer") ? "" : trimmed);
        if (token.isEmpty()) {
            return Optional.empty();
        }
        try {
            UUID accountId = jwtTokenService.accountId(token, "access");
            UUID sessionId = jwtTokenService.sessionId(token, "access");
            if (accountId == null || sessionId == null) {
                return Optional.empty();
            }
            Account account = accountRepository.findById(accountId).orElse(null);
            var session = refreshSessionRepository.findById(sessionId).orElse(null);
            if (account != null
                    && session != null
                    && session.getAccount() != null
                    && account.getAccountId() != null
                    && account.getAccountId().equals(session.getAccount().getAccountId())
                    && session.getRevokedAt() == null
                    && session.getExpiresAt() != null
                    && session.getExpiresAt().isAfter(Instant.now())
                    && account.isEnable()
                    && account.isEmailVerified()
                    && jwtTokenService.tokenVersion(token, "access") == account.getTokenVersion()) {
                return Optional.of(account.getAccountId());
            }
        } catch (JwtException | IllegalArgumentException | NullPointerException ignored) {
            return Optional.empty();
        }
        return Optional.empty();
    }
}
