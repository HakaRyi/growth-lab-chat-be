package com.go.go.auth.controllers;

import com.go.go.auth.dtos.*;
import com.go.go.auth.services.AuthService;
import com.go.go.auth.services.impl.JwtTokenService;
import com.go.go.common.security.AuthenticatedAccountResolver;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Registration, login, sessions and passwords")
public class AuthController {
  private final AuthService auth;
  private final AuthenticatedAccountResolver resolver;
  private final JwtTokenService jwt;

  @Value("${security.jwt.refresh-token-cookie-name:refreshToken}")
  private String refreshCookieName;

  @Value("${security.jwt.cookie-secure:false}")
  private boolean cookieSecure;

  @Value("${security.jwt.cookie-http-only:true}")
  private boolean cookieHttpOnly;

  @Value("${security.jwt.cookie-same-site:lax}")
  private String cookieSameSite;

  @Value("${security.jwt.refresh-token-ttl:P30D}")
  private java.time.Duration refreshTtl;

  public AuthController(
      AuthService auth, AuthenticatedAccountResolver resolver, JwtTokenService jwt) {
    this.auth = auth;
    this.resolver = resolver;
    this.jwt = jwt;
  }

  @PostMapping("/register")
  public ResponseEntity<RegistrationResponse> register(
      @Valid @RequestBody RegisterRequest request) {
    return ResponseEntity.status(201).body(auth.register(request));
  }

  @PostMapping("/login")
  public ResponseEntity<?> login(
      @Valid @RequestBody LoginRequest request,
      HttpServletRequest httpRequest,
      HttpServletResponse response) {
    LoginResult result =
        auth.login(request, httpRequest.getHeader("User-Agent"), clientIp(httpRequest));
    return result instanceof AuthResponse authResponse
        ? withRefreshCookie(authResponse, response)
        : ResponseEntity.ok(result);
  }

  @PostMapping("/mfa/challenge")
  public ResponseEntity<AuthResponse> completeMfa(
      @Valid @RequestBody MfaChallengeRequest request,
      HttpServletRequest httpRequest,
      HttpServletResponse response) {
    return withRefreshCookie(
        auth.completeMfa(
            request.getChallengeToken(),
            request.getCode(),
            httpRequest.getHeader("User-Agent"),
            clientIp(httpRequest)),
        response);
  }

  @PostMapping("/refresh")
  public ResponseEntity<AuthResponse> refresh(
      @RequestBody(required = false) TokenRequest request,
      HttpServletRequest httpRequest,
      HttpServletResponse response) {
    return withRefreshCookie(
        auth.refresh(
            new TokenRequest(refreshToken(request, httpRequest)),
            httpRequest.getHeader("User-Agent"),
            clientIp(httpRequest)),
        response);
  }

  @PostMapping("/logout")
  public MessageResponse logout(
      @RequestBody(required = false) TokenRequest request,
      HttpServletRequest httpRequest,
      HttpServletResponse response) {
    String token = refreshToken(request, httpRequest);
    if (token != null) auth.logout(new TokenRequest(token));
    response.addHeader("Set-Cookie", clearRefreshCookie().toString());
    return new MessageResponse("Logged out successfully");
  }

  @GetMapping("/verify-email")
  public MessageResponse verify(@RequestParam String token) {
    auth.verifyEmail(token);
    return new MessageResponse("Email verified successfully");
  }

  @PostMapping("/forgot-password")
  public MessageResponse forgot(@Valid @RequestBody EmailRequest request) {
    auth.forgotPassword(request);
    return new MessageResponse("If the email exists, a password reset email has been sent");
  }

  @PostMapping("/reset-password")
  public MessageResponse reset(@Valid @RequestBody ResetPasswordRequest request) {
    auth.resetPassword(request);
    return new MessageResponse("Password reset successfully");
  }

  @PostMapping("/change-password")
  @SecurityRequirement(name = "bearerAuth")
  public ResponseEntity<Void> change(
      Authentication authentication, @Valid @RequestBody ChangePasswordRequest request) {
    auth.changePassword(
        resolver.requireAccountId(authentication),
        request.getCurrentPassword(),
        request.getNewPassword());
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/sessions")
  @SecurityRequirement(name = "bearerAuth")
  public java.util.List<DeviceSessionResponse> sessions(
      Authentication authentication, HttpServletRequest request) {
    return auth.listSessions(
        resolver.requireAccountId(authentication), cookieValue(request), accessSessionId(request));
  }

  @DeleteMapping("/sessions/{sessionId}")
  @SecurityRequirement(name = "bearerAuth")
  public MessageResponse revokeSession(
      Authentication authentication, @PathVariable java.util.UUID sessionId) {
    auth.revokeSession(resolver.requireAccountId(authentication), sessionId);
    return new MessageResponse("Session revoked successfully");
  }

  @PostMapping("/sessions/logout-all")
  @SecurityRequirement(name = "bearerAuth")
  public MessageResponse logoutAll(
      Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
    auth.revokeAllSessions(resolver.requireAccountId(authentication), cookieValue(request));
    response.addHeader("Set-Cookie", clearRefreshCookie().toString());
    return new MessageResponse("All sessions revoked successfully");
  }

  @PostMapping("/mfa/setup")
  @SecurityRequirement(name = "bearerAuth")
  public MfaSetupResponse setupMfa(Authentication authentication) {
    return auth.setupMfa(resolver.requireAccountId(authentication));
  }

  @PostMapping("/mfa/verify")
  @SecurityRequirement(name = "bearerAuth")
  public MfaRecoveryCodesResponse verifyMfa(
      Authentication authentication, @Valid @RequestBody MfaCodeRequest request) {
    return auth.verifyMfa(resolver.requireAccountId(authentication), request.getCode());
  }

  @PostMapping("/mfa/disable")
  @SecurityRequirement(name = "bearerAuth")
  public MessageResponse disableMfa(
      Authentication authentication, @Valid @RequestBody MfaDisableRequest request) {
    auth.disableMfa(resolver.requireAccountId(authentication), request.getCurrentPassword());
    return new MessageResponse("MFA disabled successfully");
  }

  @PostMapping("/mfa/recovery-codes/regenerate")
  @SecurityRequirement(name = "bearerAuth")
  public MfaRecoveryCodesResponse regenerateMfaRecoveryCodes(
      Authentication authentication, @Valid @RequestBody MfaDisableRequest request) {
    return auth.regenerateMfaRecoveryCodes(
        resolver.requireAccountId(authentication), request.getCurrentPassword());
  }

  private ResponseEntity<AuthResponse> withRefreshCookie(
      AuthResponse result, HttpServletResponse response) {
    response.addHeader("Set-Cookie", refreshCookie(result.refreshToken()).toString());
    return ResponseEntity.ok(result);
  }

  private String refreshToken(TokenRequest request, HttpServletRequest httpRequest) {
    if (request != null
        && request.getRefreshToken() != null
        && !request.getRefreshToken().isBlank()) return request.getRefreshToken();
    if (httpRequest.getCookies() != null)
      for (Cookie cookie : httpRequest.getCookies())
        if (refreshCookieName.equals(cookie.getName())) return cookie.getValue();
    throw new org.springframework.web.server.ResponseStatusException(
        org.springframework.http.HttpStatus.BAD_REQUEST,
        "Refresh token is required in body or cookie");
  }

  private String cookieValue(HttpServletRequest request) {
    if (request.getCookies() != null)
      for (Cookie cookie : request.getCookies())
        if (refreshCookieName.equals(cookie.getName())) return cookie.getValue();
    return null;
  }

  private java.util.UUID accessSessionId(HttpServletRequest request) {
    String header = request.getHeader("Authorization");
    if (header == null || !header.startsWith("Bearer ")) return null;
    try {
      return jwt.sessionId(header.substring(7), "access");
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  private String clientIp(HttpServletRequest request) {
    String forwarded = request.getHeader("X-Forwarded-For");
    if (forwarded != null && !forwarded.isBlank()) return forwarded.split(",")[0].trim();
    String realIp = request.getHeader("X-Real-IP");
    return realIp == null || realIp.isBlank() ? request.getRemoteAddr() : realIp.trim();
  }

  private ResponseCookie refreshCookie(String token) {
    return ResponseCookie.from(refreshCookieName, token)
        .httpOnly(cookieHttpOnly)
        .secure(cookieSecure)
        .path("/")
        .sameSite(cookieSameSite)
        .maxAge(refreshTtl)
        .build();
  }

  private ResponseCookie clearRefreshCookie() {
    return ResponseCookie.from(refreshCookieName, "")
        .httpOnly(cookieHttpOnly)
        .secure(cookieSecure)
        .path("/")
        .sameSite(cookieSameSite)
        .maxAge(java.time.Duration.ZERO)
        .build();
  }
}
