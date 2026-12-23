package com.go.go.chat.enums;

/** Publication lifecycle state for {@code chat_channel_posts} ({@code US-CHAT-V2-19}). */
public enum ChatChannelPostStatus {
    PUBLISHED,
    DRAFT,
    SCHEDULED,
    PUBLISHING,
    ACTION_REQUIRED,
    PUBLISH_FAILED
}
