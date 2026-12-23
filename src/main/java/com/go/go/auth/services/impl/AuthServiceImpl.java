package com.go.go.auth.services.impl;

import com.go.go.auth.dtos.*;
import com.go.go.auth.entities.*;
import com.go.go.auth.repositories.*;
import com.go.go.auth.services.AuthService;
import io.jsonwebtoken.JwtException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthServiceImpl implements AuthService {
  private static final int MAX_FAILED_LOGIN_ATTEMPTS = 5;
  private static final Duration LOCKOUT_DURATION = Duration.ofMinutes(15);
  private final AccountRepository accounts;
  private final RefreshSessionRepository sessions;
  private final PasswordEncoder passwordEncoder;
  private final JwtTokenService jwt;
  private final EmailService email;
  private final TotpService totp;
  private final MfaRecoveryCodeRepository recoveryCodes;

  public AuthServiceImpl(
      AccountRepository accounts,
      RefreshSessionRepository sessions,
      PasswordEncoder passwordEncoder,
      JwtTokenService jwt,
      EmailService email,
      TotpService totp,
      MfaRecoveryCodeRepository recoveryCodes) {
    this.accounts = accounts;
    this.sessions = sessions;
    this.passwordEncoder = passwordEncoder;
    this.jwt = jwt;
    this.email = email;
    this.totp = totp;
    this.recoveryCodes = recoveryCodes;
  }

  @Override
  @Transactional
  public RegistrationResponse register(RegisterRequest request) {
    if (!request.getPassword().equals(request.getConfirmPassword())) {
      throw error(HttpStatus.BAD_REQUEST, "Passwords do not match");
    }
    String normalized = request.getEmail().trim().toLowerCase();
    if (accounts.existsByEmailIgnoreCase(normalized))
      throw error(HttpStatus.CONFLICT, "Email is already registered");
    Account account =
        Account.builder()
            .email(normalized)
            .displayName(request.getName().trim())
            .password(passwordEncoder.encode(request.getPassword()))
            .enable(true)
            .emailVerified(false)
            .provider(Provider.SELF)
            .createdAt(Instant.now())
            .updatedAt(Instant.now())
            .build();
    account = accounts.save(account);
    String verificationToken =
        jwt.oneTimeToken(account.getAccountId(), "verify", Duration.ofHours(24));
    account.setEmailVerificationTokenHash(hash(verificationToken));
    account.setEmailVerificationExpiresAt(Instant.now().plus(Duration.ofHours(24)));
    accounts.save(account);
    email.sendVerification(account.getEmail(), verificationToken);
    return new RegistrationResponse(
        account.getAccountId(),
        account.getEmail(),
        account.getDisplayName(),
        false,
        "Verification email sent");
  }

  @Override
  public LoginResult login(LoginRequest request, String userAgent, String ipAddress) {
    Account account =
        accounts
            .findByEmailIgnoreCase(request.getEmail().trim())
            .orElseThrow(() -> error(HttpStatus.UNAUTHORIZED, "Invalid email or password"));
    Instant now = Instant.now();
    if (account.getLockedUntil() != null && account.getLockedUntil().isAfter(now)) {
      throw error(HttpStatus.TOO_MANY_REQUESTS, lockoutMessage(account.getLockedUntil(), now));
    }
    if (account.getLockedUntil() != null) {
      account.setLockedUntil(null);
      account.setFailedLoginAttempts(0);
    }
    if (!account.isEnable() || !account.isEmailVerified())
      throw error(HttpStatus.UNAUTHORIZED, "Account is disabled or email is not verified");
    if (!passwordEncoder.matches(request.getPassword(), account.getPassword())) {
      account.setFailedLoginAttempts(account.getFailedLoginAttempts() + 1);
      account.setLastFailedLoginAt(now);
      if (account.getFailedLoginAttempts() >= MAX_FAILED_LOGIN_ATTEMPTS) {
        account.setLockedUntil(now.plus(LOCKOUT_DURATION));
        accounts.save(account);
        throw error(HttpStatus.TOO_MANY_REQUESTS, lockoutMessage(account.getLockedUntil(), now));
      }
      accounts.save(account);
      throw error(HttpStatus.UNAUTHORIZED, "Invalid email or password");
    }
    account.setFailedLoginAttempts(0);
    account.setLockedUntil(null);
    account.setLastFailedLoginAt(null);
    accounts.save(account);
    if (account.isMfaEnabled())
      return new MfaChallengeResponse(
          true, jwt.mfaChallengeToken(account, "EMAIL"), Instant.now().plus(Duration.ofMinutes(5)));
    return issue(account, userAgent, ipAddress, "EMAIL");
  }

  @Override
  @Transactional
  public AuthResponse completeMfa(
      String challengeToken, String code, String userAgent, String ipAddress) {
    var claims = jwt.parse(challengeToken, "mfa");
    Account account =
        accounts
            .findById(UUID.fromString(claims.getSubject()))
            .orElseThrow(
                () -> error(HttpStatus.UNAUTHORIZED, "MFA challenge is invalid or expired"));
    if (!account.isMfaEnabled()
        || (!totp.matches(totp.decrypt(account.getMfaSecretEncrypted()), code, Instant.now())
            && !consumeRecoveryCode(account, code)))
      throw error(HttpStatus.UNAUTHORIZED, "Invalid MFA code or recovery code");
    return issue(account, userAgent, ipAddress, claims.get("provider", String.class));
  }

  private AuthResponse issue(
      Account account, String userAgent, String ipAddress, String authProvider) {
    String refresh = jwt.refreshToken(account);
    Instant now = Instant.now();
    RefreshSession session =
        sessions.save(
            RefreshSession.builder()
                .account(account)
                .tokenHash(hash(refresh))
                .issuedAt(now)
                .lastUsedAt(now)
                .expiresAt(jwt.refreshExpiresAt())
                .userAgent(userAgent)
                .ipAddress(ipAddress)
                .authProvider(authProvider)
                .build());
    String access = jwt.accessToken(account, session.getId());
    return new AuthResponse(
        access,
        refresh,
        "Bearer",
        jwt.accessExpiresAt(),
        account.getAccountId(),
        account.getEmail(),
        account.getDisplayName());
  }

  @Override
  @Transactional
  public AuthResponse refresh(TokenRequest request, String userAgent, String ipAddress) {
    var session =
        sessions
            .findByTokenHash(hash(request.getRefreshToken()))
            .orElseThrow(() -> error(HttpStatus.UNAUTHORIZED, "Invalid refresh token"));
    if (session.getRevokedAt() != null || session.getExpiresAt().isBefore(Instant.now()))
      throw error(HttpStatus.UNAUTHORIZED, "Refresh token expired or revoked");
    if (!session.getAccount().isEnable() || !session.getAccount().isEmailVerified())
      throw error(HttpStatus.UNAUTHORIZED, "Account is disabled or email is not verified");
    jwt.parse(request.getRefreshToken(), "refresh");
    session.setRevokedAt(Instant.now());
    session.setLastUsedAt(Instant.now());
    return issue(session.getAccount(), userAgent, ipAddress, session.getAuthProvider());
  }

  @Override
  @Transactional
  public void logout(TokenRequest request) {
    sessions
        .findByTokenHash(hash(request.getRefreshToken()))
        .ifPresent(s -> s.setRevokedAt(Instant.now()));
  }

  @Override
  @Transactional
  public void verifyEmail(String token) {
    Account account =
        accounts
            .findById(parseOneTimeAccountId(token, "verify"))
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Account not found"));
    if (account.isEmailVerified()
        || account.getEmailVerificationTokenHash() == null
        || account.getEmailVerificationUsedAt() != null
        || account.getEmailVerificationExpiresAt() == null
        || account.getEmailVerificationExpiresAt().isBefore(Instant.now())
        || !account.getEmailVerificationTokenHash().equals(hash(token))) {
      throw error(
          HttpStatus.BAD_REQUEST, "Verification token is invalid, expired, or already used");
    }
    account.setEmailVerified(true);
    account.setUpdatedAt(Instant.now());
    account.setEmailVerificationUsedAt(Instant.now());
    account.setEmailVerificationTokenHash(null);
  }

  @Override
  public void forgotPassword(EmailRequest request) {
    accounts
        .findByEmailIgnoreCase(request.getEmail().trim())
        .ifPresent(
            a -> {
              String token = jwt.oneTimeToken(a.getAccountId(), "reset", Duration.ofMinutes(30));
              a.setPasswordResetTokenHash(hash(token));
              a.setPasswordResetExpiresAt(Instant.now().plus(Duration.ofMinutes(30)));
              a.setPasswordResetUsedAt(null);
              accounts.save(a);
              email.sendPasswordReset(a.getEmail(), token);
            });
  }

  @Override
  @Transactional
  public void resetPassword(ResetPasswordRequest request) {
    Account account =
        accounts
            .findById(parseOneTimeAccountId(request.getToken(), "reset"))
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Account not found"));
    if (account.getPasswordResetTokenHash() == null
        || account.getPasswordResetUsedAt() != null
        || account.getPasswordResetExpiresAt() == null
        || account.getPasswordResetExpiresAt().isBefore(Instant.now())
        || !account.getPasswordResetTokenHash().equals(hash(request.getToken()))) {
      throw error(HttpStatus.BAD_REQUEST, "Reset token is invalid, expired, or already used");
    }
    account.setPassword(passwordEncoder.encode(request.getNewPassword()));
    account.setUpdatedAt(Instant.now());
    account.setPasswordResetUsedAt(Instant.now());
    account.setPasswordResetTokenHash(null);
    revokeAll(account);
  }

  @Override
  @Transactional
  public void changePassword(UUID accountId, String currentPassword, String newPassword) {
    Account account =
        accounts
            .findById(accountId)
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Account not found"));
    if (!passwordEncoder.matches(currentPassword, account.getPassword()))
      throw error(HttpStatus.UNAUTHORIZED, "Current password is incorrect");
    account.setPassword(passwordEncoder.encode(newPassword));
    account.setUpdatedAt(Instant.now());
    revokeAll(account);
  }

  @Override
  @Transactional
  public MfaSetupResponse setupMfa(UUID accountId) {
    Account account =
        accounts
            .findById(accountId)
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Account not found"));
    if (account.isMfaEnabled()) throw error(HttpStatus.CONFLICT, "MFA is already enabled");
    String secret = totp.generateSecret();
    account.setMfaSecretEncrypted(totp.encrypt(secret));
    accounts.save(account);
    return new MfaSetupResponse(secret, totp.otpauthUri(account.getEmail(), secret));
  }

  @Override
  @Transactional
  public MfaRecoveryCodesResponse verifyMfa(UUID accountId, String code) {
    Account account =
        accounts
            .findById(accountId)
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Account not found"));
    if (account.isMfaEnabled()) throw error(HttpStatus.CONFLICT, "MFA is already enabled");
    if (account.getMfaSecretEncrypted() == null)
      throw error(HttpStatus.BAD_REQUEST, "MFA setup has not been started");
    if (!totp.matches(totp.decrypt(account.getMfaSecretEncrypted()), code, Instant.now()))
      throw error(HttpStatus.BAD_REQUEST, "Invalid MFA code");
    account.setMfaEnabled(true);
    account.setMfaEnabledAt(Instant.now());
    accounts.save(account);
    return replaceRecoveryCodes(account);
  }

  @Override
  @Transactional
  public void disableMfa(UUID accountId, String currentPassword) {
    Account account =
        accounts
            .findById(accountId)
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Account not found"));
    if (!account.isMfaEnabled()) throw error(HttpStatus.CONFLICT, "MFA is not enabled");
    if (!passwordEncoder.matches(currentPassword, account.getPassword()))
      throw error(HttpStatus.UNAUTHORIZED, "Current password is incorrect");
    account.setMfaEnabled(false);
    account.setMfaSecretEncrypted(null);
    account.setMfaEnabledAt(null);
    accounts.save(account);
    revokeAll(account);
  }

  @Override
  @Transactional
  public MfaRecoveryCodesResponse regenerateMfaRecoveryCodes(
      UUID accountId, String currentPassword) {
    Account account =
        accounts
            .findById(accountId)
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Account not found"));
    if (!account.isMfaEnabled()) throw error(HttpStatus.CONFLICT, "MFA is not enabled");
    if (!passwordEncoder.matches(currentPassword, account.getPassword()))
      throw error(HttpStatus.UNAUTHORIZED, "Current password is incorrect");
    return replaceRecoveryCodes(account);
  }

  private MfaRecoveryCodesResponse replaceRecoveryCodes(Account account) {
    recoveryCodes.deleteByAccountAccountId(account.getAccountId());
    java.util.List<String> plainCodes = totp.generateRecoveryCodes(10);
    Instant now = Instant.now();
    recoveryCodes.saveAll(
        plainCodes.stream()
            .map(
                code ->
                    MfaRecoveryCode.builder()
                        .account(account)
                        .codeHash(totp.hashRecoveryCode(code))
                        .createdAt(now)
                        .build())
            .toList());
    return new MfaRecoveryCodesResponse(
        "Recovery codes generated. Store them securely; each code works once.", plainCodes);
  }

  private boolean consumeRecoveryCode(Account account, String code) {
    String normalized = totp.normalizeRecoveryCode(code);
    if (normalized.length() != 10) return false;
    return recoveryCodes
        .findByAccountAccountIdAndCodeHashAndUsedAtIsNull(
            account.getAccountId(), totp.hashRecoveryCode(normalized))
        .map(
            entry -> {
              entry.setUsedAt(Instant.now());
              recoveryCodes.save(entry);
              return true;
            })
        .orElse(false);
  }

  @Override
  @Transactional(readOnly = true)
  public java.util.List<DeviceSessionResponse> listSessions(
      UUID accountId, String currentRefreshToken, UUID currentSessionId) {
    String currentHash = currentRefreshToken == null ? null : hash(currentRefreshToken);
    Instant now = Instant.now();
    return sessions.findByAccountAccountIdOrderByIssuedAtDesc(accountId).stream()
        .map(
            session ->
                new DeviceSessionResponse(
                    session.getId(),
                    deviceName(session.getUserAgent()),
                    providerName(session.getAuthProvider()),
                    session.getIpAddress(),
                    session.getIssuedAt(),
                    session.getLastUsedAt(),
                    session.getExpiresAt(),
                    session.getRevokedAt() == null
                        && session.getExpiresAt().isAfter(now)
                        && (session.getId().equals(currentSessionId)
                            || session.getTokenHash().equals(currentHash)),
                    session.getRevokedAt() != null
                        ? "REVOKED"
                        : session.getExpiresAt().isAfter(now) ? "ACTIVE" : "EXPIRED"))
        .toList();
  }

  @Override
  @Transactional
  public void revokeSession(UUID accountId, UUID sessionId) {
    sessions
        .findByIdAndAccountAccountId(sessionId, accountId)
        .ifPresent(session -> session.setRevokedAt(Instant.now()));
  }

  @Override
  @Transactional
  public void revokeAllSessions(UUID accountId, String currentRefreshToken) {
    sessions.revokeActiveByAccountId(accountId, Instant.now());
    accounts
        .findById(accountId)
        .ifPresent(
            account -> {
              account.setTokenVersion(account.getTokenVersion() + 1);
              accounts.save(account);
            });
  }

  private String deviceName(String userAgent) {
    if (userAgent == null || userAgent.isBlank()) return "Unknown device";
    if (userAgent.contains("CocCoc") || userAgent.contains("coc_coc_browser")) return "Coc Coc";
    if (userAgent.contains("Edg")) return "Microsoft Edge";
    if (userAgent.contains("OPR") || userAgent.contains("Opera")) return "Opera";
    if (userAgent.contains("Chrome")) return "Google Chrome";
    if (userAgent.contains("Firefox")) return "Mozilla Firefox";
    if (userAgent.contains("Safari")) return "Safari";
    return "Other browser";
  }

  private String providerName(String provider) {
    return provider == null || provider.isBlank() ? "EMAIL" : provider;
  }

  private void revokeAll(Account account) {
    sessions.findAll().stream()
        .filter(
            s ->
                s.getAccount().getAccountId().equals(account.getAccountId())
                    && s.getRevokedAt() == null)
        .forEach(s -> s.setRevokedAt(Instant.now()));
    account.setTokenVersion(account.getTokenVersion() + 1);
    accounts.save(account);
  }

  private String hash(String value) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private String lockoutMessage(Instant lockedUntil, Instant now) {
    long seconds = Math.max(1, Duration.between(now, lockedUntil).toSeconds());
    long minutes = seconds / 60;
    long remainingSeconds = seconds % 60;
    return minutes > 0
        ? "Account temporarily locked. Try again in "
            + minutes
            + " minutes and "
            + remainingSeconds
            + " seconds."
        : "Account temporarily locked. Try again in " + remainingSeconds + " seconds.";
  }

  private UUID parseOneTimeAccountId(String token, String type) {
    try {
      return jwt.accountId(token, type);
    } catch (JwtException | IllegalArgumentException exception) {
      throw error(HttpStatus.BAD_REQUEST, "Token is invalid or expired");
    }
  }

  private ResponseStatusException error(HttpStatus status, String message) {
    return new ResponseStatusException(status, message);
  }
}
