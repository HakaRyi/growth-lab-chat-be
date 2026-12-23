package com.go.go.standalone;

import com.go.go.auth.contract.AccessTokenAuthenticator;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class StandaloneJwtService implements AccessTokenAuthenticator {

    private final String issuer;
    private final SecretKey signingKey;
    private final Duration accessTokenTtl;
    private final StandaloneDirectoryStore directoryStore;

    public StandaloneJwtService(
            @Value("${security.jwt.issuer:growth-lab-chat}") String issuer,
            @Value("${security.jwt.secret}") String secret,
            @Value("${security.jwt.access-token-ttl:PT24H}") Duration accessTokenTtl,
            StandaloneDirectoryStore directoryStore) {
        this.issuer = issuer;
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.accessTokenTtl = accessTokenTtl;
        this.directoryStore = directoryStore;
    }

    public String issueAccessToken(UUID accountId) {
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plus(accessTokenTtl);
        return Jwts.builder()
                .issuer(issuer)
                .subject(accountId.toString())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey)
                .compact();
    }

    @Override
    public Optional<UUID> authenticateAccessToken(String rawBearerToken) {
        if (rawBearerToken == null || rawBearerToken.isBlank()) {
            return Optional.empty();
        }
        String token = rawBearerToken.startsWith("Bearer ")
                ? rawBearerToken.substring("Bearer ".length()).trim()
                : rawBearerToken.trim();
        if (token.isEmpty()) {
            return Optional.empty();
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .requireIssuer(issuer)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            UUID accountId = UUID.fromString(claims.getSubject());
            return directoryStore.isAccountEnabled(accountId) ? Optional.of(accountId) : Optional.empty();
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
