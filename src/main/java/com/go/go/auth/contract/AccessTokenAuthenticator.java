package com.go.go.auth.contract;

import java.util.Optional;
import java.util.UUID;

public interface AccessTokenAuthenticator {

    Optional<UUID> authenticateAccessToken(String rawBearerToken);
}
