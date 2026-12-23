package com.go.go.chat.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;
import java.util.UUID;

public record UpdateChatMessageRequest(
        String content,
        List<UUID> mentionedAccountIds,
        Boolean mentionAll) {

    public UpdateChatMessageRequest(String content) {
        this(content, null, null);
    }

    @JsonIgnore
    public boolean isMentionAllEnabled() {
        return Boolean.TRUE.equals(mentionAll);
    }
}
