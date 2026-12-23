package com.go.go.auth.services.impl;

import com.go.go.auth.entities.*;
import com.go.go.auth.repositories.*;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

@Component
public class OAuth2SuccessHandler implements AuthenticationSuccessHandler {
  private final AccountRepository accounts;
  private final RefreshSessionRepository sessions;
  private final JwtTokenService jwt;
  private final PasswordEncoder passwordEncoder;

  @Value("${app.frontend-url:http://localhost:3000}")
  private String frontendUrl;

  @Value("${security.jwt.refresh-token-cookie-name:refreshToken}")
  private String cookieName;

  @Value("${security.jwt.cookie-secure:false}")
  private boolean secure;

  @Value("${security.jwt.cookie-http-only:true}")
  private boolean httpOnly;

  @Value("${security.jwt.cookie-same-site:lax}")
  private String sameSite;

  @Value("${security.jwt.refresh-token-ttl:P30D}")
  private java.time.Duration refreshTtl;

  public OAuth2SuccessHandler(
      AccountRepository accounts,
      RefreshSessionRepository sessions,
      JwtTokenService jwt,
      PasswordEncoder passwordEncoder) {
    this.accounts = accounts;
    this.sessions = sessions;
    this.jwt = jwt;
    this.passwordEncoder = passwordEncoder;
  }

  @Override
  public void onAuthenticationSuccess(
      HttpServletRequest request, HttpServletResponse response, Authentication authentication)
      throws IOException, ServletException {
    OAuth2User user = (OAuth2User) authentication.getPrincipal();
    String email =
        String.valueOf(user.getAttributes().getOrDefault("email", "")).trim().toLowerCase();
    if (email.isBlank()) {
      response.sendError(400, "Google account did not provide an email");
      return;
    }
    String subject = String.valueOf(user.getAttributes().getOrDefault("sub", ""));
    String name = String.valueOf(user.getAttributes().getOrDefault("name", email));
    String avatar = String.valueOf(user.getAttributes().getOrDefault("picture", ""));
    Account account =
        accounts
            .findByEmailIgnoreCase(email)
            .orElseGet(
                () ->
                    Account.builder()
                        .email(email)
                        .displayName(name)
                        .password(passwordEncoder.encode(UUID.randomUUID().toString()))
                        .provider(Provider.GOOGLE)
                        .createdAt(Instant.now())
                        .updatedAt(Instant.now())
                        .build());
    Instant now = Instant.now();
    if (account.getLockedUntil() != null && account.getLockedUntil().isAfter(now)) {
      String message = lockoutMessage(account.getLockedUntil(), now);
      response.sendRedirect(
          frontendUrl
              + "/login?oauth=locked&message="
              + java.net.URLEncoder.encode(message, StandardCharsets.UTF_8));
      return;
    }
    account.setProvider(Provider.GOOGLE);
    account.setGoogleSubject(subject);
    account.setEmailVerified(true);
    account.setEnable(true);
    account.setFailedLoginAttempts(0);
    account.setLockedUntil(null);
    account.setLastFailedLoginAt(null);
    account.setUpdatedAt(now);
    if (account.getDisplayName() == null || account.getDisplayName().isBlank())
      account.setDisplayName(name);
    if (account.getAvatarUrl() == null && !avatar.isBlank()) account.setAvatarUrl(avatar);
    account = accounts.save(account);
    if (account.isMfaEnabled()) {
      String challenge = jwt.mfaChallengeToken(account, "GOOGLE");
      response.sendRedirect(
          frontendUrl
              + "/login?oauth=mfa&challengeToken="
              + java.net.URLEncoder.encode(challenge, StandardCharsets.UTF_8));
      return;
    }
    String refresh = jwt.refreshToken(account), hash = hash(refresh);
    RefreshSession session =
        sessions.save(
            RefreshSession.builder()
                .account(account)
                .tokenHash(hash)
                .issuedAt(now)
                .lastUsedAt(now)
                .expiresAt(jwt.refreshExpiresAt())
                .userAgent(request.getHeader("User-Agent"))
                .ipAddress(clientIp(request))
                .authProvider("GOOGLE")
                .build());
    String access = jwt.accessToken(account, session.getId());
    response.addHeader(
        "Set-Cookie",
        ResponseCookie.from(cookieName, refresh)
            .httpOnly(httpOnly)
            .secure(secure)
            .sameSite(sameSite)
            .path("/")
            .maxAge(refreshTtl)
            .build()
            .toString());
    response.sendRedirect(
        frontendUrl
            + "/oauth/callback?accessToken="
            + java.net.URLEncoder.encode(access, StandardCharsets.UTF_8));
  }

  private String hash(String value) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  private String clientIp(HttpServletRequest request) {
    String forwarded = request.getHeader("X-Forwarded-For");
    if (forwarded != null && !forwarded.isBlank()) return forwarded.split(",")[0].trim();
    String realIp = request.getHeader("X-Real-IP");
    return realIp == null || realIp.isBlank() ? request.getRemoteAddr() : realIp.trim();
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
}
