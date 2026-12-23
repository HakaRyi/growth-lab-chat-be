package com.go.go.auth.services;

import com.go.go.auth.dtos.*;

public interface AuthService {
  RegistrationResponse register(RegisterRequest request);

  LoginResult login(LoginRequest request, String userAgent, String ipAddress);

  AuthResponse completeMfa(String challengeToken, String code, String userAgent, String ipAddress);

  AuthResponse refresh(TokenRequest request, String userAgent, String ipAddress);

  void logout(TokenRequest request);

  void verifyEmail(String token);

  void forgotPassword(EmailRequest request);

  void resetPassword(ResetPasswordRequest request);

  void changePassword(java.util.UUID accountId, String currentPassword, String newPassword);

  java.util.List<DeviceSessionResponse> listSessions(
      java.util.UUID accountId, String currentRefreshToken, java.util.UUID currentSessionId);

  void revokeSession(java.util.UUID accountId, java.util.UUID sessionId);

  void revokeAllSessions(java.util.UUID accountId, String currentRefreshToken);

  MfaSetupResponse setupMfa(java.util.UUID accountId);

  MfaRecoveryCodesResponse verifyMfa(java.util.UUID accountId, String code);

  void disableMfa(java.util.UUID accountId, String currentPassword);

  MfaRecoveryCodesResponse regenerateMfaRecoveryCodes(
      java.util.UUID accountId, String currentPassword);
}
