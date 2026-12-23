package com.go.go.common.security;

import java.util.UUID;

/**
 * Authenticated caller. {@code systemAdmin} reflects the account-level ADMIN role only;
 * project permissions are always decided from project membership.
 */
public record CurrentActor(UUID accountId, boolean systemAdmin) {
}
