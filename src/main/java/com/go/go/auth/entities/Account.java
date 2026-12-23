package com.go.go.auth.entities;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "accounts")
public class Account {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  @Column(name = "id")
  private UUID accountId;

  @Column(name = "email", nullable = false, length = 320)
  private String email;

  @Column(name = "password_hash", length = 255)
  private String password;

  @Column(name = "display_name", length = 120)
  private String displayName;

  @Column(name = "avatar_url", columnDefinition = "text")
  private String avatarUrl;

  @Column(name = "is_enabled")
  @Builder.Default
  private boolean enable = true;

  @Column(name = "disabled_at")
  private Instant disabledAt;

  @Column(name = "email_verified")
  @Builder.Default
  private boolean emailVerified = false;

  @Column(name = "failed_login_attempts", nullable = false)
  private int failedLoginAttempts;

  @Column(name = "locked_until")
  private Instant lockedUntil;

  @Column(name = "last_failed_login_at")
  private Instant lastFailedLoginAt;

  @Column(name = "token_version", nullable = false)
  private long tokenVersion;

  @Column(name = "email_verification_token_hash", length = 128)
  private String emailVerificationTokenHash;

  @Column(name = "email_verification_expires_at")
  private Instant emailVerificationExpiresAt;

  @Column(name = "email_verification_used_at")
  private Instant emailVerificationUsedAt;

  @Column(name = "password_reset_token_hash", length = 128)
  private String passwordResetTokenHash;

  @Column(name = "password_reset_expires_at")
  private Instant passwordResetExpiresAt;

  @Column(name = "password_reset_used_at")
  private Instant passwordResetUsedAt;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Enumerated(EnumType.STRING)
  @Builder.Default
  private Provider provider = Provider.SELF;

  @Column(name = "google_subject", length = 255)
  private String googleSubject;

  @Column(name = "mfa_enabled", nullable = false)
  @Builder.Default
  private boolean mfaEnabled = false;

  @Column(name = "mfa_secret_encrypted", columnDefinition = "text")
  private String mfaSecretEncrypted;

  @Column(name = "mfa_enabled_at")
  private Instant mfaEnabledAt;
}
