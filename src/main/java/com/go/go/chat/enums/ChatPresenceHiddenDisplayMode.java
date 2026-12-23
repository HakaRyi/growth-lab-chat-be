package com.go.go.chat.enums;

/**
 * Configurable display state shown to observers when an account hides its own Presence (AC-12).
 * Product has not finalized Offline vs Unavailable, so both are supported via configuration.
 */
public enum ChatPresenceHiddenDisplayMode {
    OFFLINE,
    UNAVAILABLE;

    public ChatPresenceStatus toPresenceStatus() {
        return this == OFFLINE ? ChatPresenceStatus.OFFLINE : ChatPresenceStatus.UNAVAILABLE;
    }
}
