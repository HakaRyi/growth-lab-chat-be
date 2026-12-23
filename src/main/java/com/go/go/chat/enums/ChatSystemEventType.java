package com.go.go.chat.enums;

/**
 * Structured system event types persisted inside {@code chat_messages} for Group Chat activity pills
 * (e.g., member added, joined via invite link, approved, left, removed, admin transferred, archived).
 */
public enum ChatSystemEventType {
    MEMBER_ADDED,
    MEMBER_JOINED_BY_LINK,
    MEMBER_APPROVED,
    MEMBER_LEFT,
    MEMBER_REMOVED,
    ADMIN_TRANSFERRED,
    GROUP_ARCHIVED,
    ROOM_APPEARANCE_UPDATED,
    ROOM_APPEARANCE_RESET
}
