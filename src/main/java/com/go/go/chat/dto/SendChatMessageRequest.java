package com.go.go.chat.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

@RequireContentOrAttachment
public record SendChatMessageRequest(
        @NotNull UUID clientMessageId,
        String content,
        UUID replyToMessageId,
        List<UUID> attachmentIds,
        List<UUID> mentionedAccountIds,
        Boolean mentionAll,
        SendChatMessageGifRequest gif) implements RequireContentOrAttachment.ContentOrAttachmentAware {

    public SendChatMessageRequest(UUID clientMessageId, String content) {
        this(clientMessageId, content, null, null, null, null, null);
    }

    public SendChatMessageRequest(UUID clientMessageId, String content, UUID replyToMessageId) {
        this(clientMessageId, content, replyToMessageId, null, null, null, null);
    }

    public SendChatMessageRequest(
            UUID clientMessageId,
            String content,
            UUID replyToMessageId,
            List<UUID> attachmentIds,
            List<UUID> mentionedAccountIds,
            Boolean mentionAll) {
        this(clientMessageId, content, replyToMessageId, attachmentIds, mentionedAccountIds, mentionAll, null);
    }

    @Override
    public boolean hasGif() {
        return gif != null;
    }

    @JsonIgnore
    public boolean isMentionAllEnabled() {
        return Boolean.TRUE.equals(mentionAll);
    }
}
