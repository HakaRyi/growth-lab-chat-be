package com.go.go.chat.enums;

/**
 * Supported Chat Module API actions protected by distributed Redis rate limiting.
 */
public enum ChatRateLimitAction {
    MESSAGE_SEND("message-send"),
    ATTACHMENT_UPLOAD("attachment-upload"),
    INVITE_CREATE("invite-create"),
    INVITE_REDEEM("invite-redeem"),
    CHANNEL_POST_CREATE("channel-post-create");

    private final String keySegment;

    ChatRateLimitAction(String keySegment) {
        this.keySegment = keySegment;
    }

    /** Returns the sanitized Redis key segment and metric tag for this action. */
    public String keySegment() {
        return keySegment;
    }
}
