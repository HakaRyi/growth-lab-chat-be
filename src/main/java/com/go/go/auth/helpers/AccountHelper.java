package com.go.go.auth.helpers;

import java.util.UUID;

public class AccountHelper {
    public static UUID parseUUID(String uuid) {
        return UUID.fromString(uuid);
    }
}
