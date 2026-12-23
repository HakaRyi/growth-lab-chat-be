package com.go.go.chat.enums;

/**
 * Lifecycle status of a Chat room, especially Project Default Groups
 * ({@code PENDING_ACTIVATION} / {@code SUSPENDED_MIN_MEMBERS}) and archived rooms.
 */
public enum ChatRoomStatus {
    ACTIVE,
    PENDING_ACTIVATION,
    SUSPENDED_MIN_MEMBERS,
    ARCHIVED
}
