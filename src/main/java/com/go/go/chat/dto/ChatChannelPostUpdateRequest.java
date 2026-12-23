package com.go.go.chat.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.go.go.chat.contract.ChatPostCategory;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ChatChannelPostUpdateRequest(
        String title,
        ChatPostCategory postCategory,
        String content,
        List<UUID> mentionedAccountIds,
        Boolean mentionAll,
        String contentHtml,
        Instant scheduledAt,
        String scheduleTimezone) {

    public ChatChannelPostUpdateRequest(String title, ChatPostCategory postCategory, String content) {
        this(title, postCategory, content, null, null, null, null, null);
    }

    public ChatChannelPostUpdateRequest(
            String title,
            ChatPostCategory postCategory,
            String content,
            List<UUID> mentionedAccountIds,
            Boolean mentionAll) {
        this(title, postCategory, content, mentionedAccountIds, mentionAll, null, null, null);
    }

    public ChatChannelPostUpdateRequest(
            String title,
            ChatPostCategory postCategory,
            String content,
            List<UUID> mentionedAccountIds,
            Boolean mentionAll,
            String contentHtml) {
        this(title, postCategory, content, mentionedAccountIds, mentionAll, contentHtml, null, null);
    }

    @JsonIgnore
    public boolean isMentionAllEnabled() {
        return Boolean.TRUE.equals(mentionAll);
    }
}
