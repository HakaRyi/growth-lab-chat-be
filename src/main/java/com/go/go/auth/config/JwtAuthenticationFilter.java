package com.go.go.auth.config;
import com.go.go.auth.entities.Account;
import com.go.go.auth.repositories.AccountRepository;
import com.go.go.auth.repositories.RefreshSessionRepository;
import com.go.go.auth.services.impl.JwtTokenService;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.*; import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.filter.OncePerRequestFilter;
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
 private final JwtTokenService jwt; private final AccountRepository accounts; private final RefreshSessionRepository sessions;
 public JwtAuthenticationFilter(ObjectProvider<JwtTokenService> jwtProvider, ObjectProvider<AccountRepository> accountProvider, ObjectProvider<RefreshSessionRepository> sessionProvider) { this.jwt=jwtProvider.getIfAvailable(); this.accounts=accountProvider.getIfAvailable(); this.sessions=sessionProvider.getIfAvailable(); }
 @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException {
  String h=request.getHeader("Authorization");
  if(jwt != null && accounts != null && sessions != null && h!=null&&h.startsWith("Bearer ")) try { String token=h.substring(7); Account a=accounts.findById(jwt.accountId(token,"access")).orElse(null); var session=sessions.findById(jwt.sessionId(token,"access")).orElse(null); if(a!=null&&session!=null&&session.getAccount().getAccountId().equals(a.getAccountId())&&session.getRevokedAt()==null&&session.getExpiresAt().isAfter(java.time.Instant.now())&&a.isEnable()&&a.isEmailVerified()&&jwt.tokenVersion(token,"access")==a.getTokenVersion()) SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(a.getAccountId().toString(),null,java.util.List.of())); } catch(JwtException|IllegalArgumentException ignored) {}
  chain.doFilter(request,response);
 }
}
