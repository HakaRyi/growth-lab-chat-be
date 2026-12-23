package com.go.go.common.security;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class AuthenticatedAccountResolver {

    /** Authority carrying the system-level ADMIN role (never derived from project membership). */
    public static final String SYSTEM_ADMIN_AUTHORITY = "ROLE_ADMIN";

    public CurrentActor requireActor(Authentication authentication) {
        UUID accountId = requireAccountId(authentication);
        boolean systemAdmin = authentication.getAuthorities().stream()
                .anyMatch(authority -> SYSTEM_ADMIN_AUTHORITY.equals(authority.getAuthority()));
        return new CurrentActor(accountId, systemAdmin);
    }

    public UUID requireAccountId(Authentication authentication) {
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required");
        }

        try {
            return UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Authenticated principal must identify an account UUID",
                    exception);
        }
    }
}
