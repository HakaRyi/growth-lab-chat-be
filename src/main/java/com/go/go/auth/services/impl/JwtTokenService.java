package com.go.go.auth.services.impl;

import com.go.go.auth.entities.Account;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JwtTokenService {
  private final SecretKey key;
  private final String issuer;
  private final Duration accessTtl;
  private final Duration refreshTtl;

  public JwtTokenService(
      @Value("${security.jwt.secret}") String secret,
      @Value("${security.jwt.issuer:go-api}") String issuer,
      @Value("${security.jwt.access-token-ttl:PT15M}") Duration accessTtl,
      @Value("${security.jwt.refresh-token-ttl:P30D}") Duration refreshTtl) {
    if (secret == null || secret.length() < 32)
      throw new IllegalArgumentException("JWT secret must have at least 32 characters");
    this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    this.issuer = issuer;
    this.accessTtl = accessTtl;
    this.refreshTtl = refreshTtl;
  }

  public String accessToken(Account account) {
    return create(account, "access", accessTtl, null);
  }

  public String accessToken(Account account, UUID sessionId) {
    return create(account, "access", accessTtl, sessionId);
  }

  public String refreshToken(Account account) {
    return create(account, "refresh", refreshTtl);
  }

  public String oneTimeToken(UUID accountId, String type, Duration ttl) {
    Instant now = Instant.now();
    return Jwts.builder()
        .subject(accountId.toString())
        .issuer(issuer)
        .id(UUID.randomUUID().toString())
        .claim("typ", type)
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plus(ttl)))
        .signWith(key)
        .compact();
  }

  public String mfaChallengeToken(Account account, String provider) {
    Instant now = Instant.now();
    return Jwts.builder()
        .subject(account.getAccountId().toString())
        .issuer(issuer)
        .id(UUID.randomUUID().toString())
        .claim("typ", "mfa")
        .claim("provider", provider)
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plus(Duration.ofMinutes(5))))
        .signWith(key)
        .compact();
  }

  private String create(Account account, String type, Duration ttl) {
    return create(account, type, ttl, null);
  }

  private String create(Account account, String type, Duration ttl, UUID sessionId) {
    Instant now = Instant.now();
    var builder =
        Jwts.builder()
            .subject(account.getAccountId().toString())
            .issuer(issuer)
            .id(UUID.randomUUID().toString())
            .claim("typ", type)
            .claim("ver", account.getTokenVersion())
            .claim("email", account.getEmail())
            .claim("name", account.getDisplayName());
    if (sessionId != null) builder.claim("sid", sessionId.toString());
    return builder
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plus(ttl)))
        .signWith(key)
        .compact();
  }

  public Claims parse(String token, String expectedType) {
    Claims claims =
        Jwts.parser()
            .verifyWith(key)
            .requireIssuer(issuer)
            .build()
            .parseSignedClaims(token)
            .getPayload();
    if (!expectedType.equals(claims.get("typ", String.class)))
      throw new JwtException("Invalid token type");
    return claims;
  }

  public UUID accountId(String token, String type) {
    return UUID.fromString(parse(token, type).getSubject());
  }

  public long tokenVersion(String token, String type) {
    return parse(token, type).get("ver", Number.class).longValue();
  }

  public UUID sessionId(String token, String type) {
    return UUID.fromString(parse(token, type).get("sid", String.class));
  }

  public Instant accessExpiresAt() {
    return Instant.now().plus(accessTtl);
  }

  public Instant refreshExpiresAt() {
    return Instant.now().plus(refreshTtl);
  }
}
