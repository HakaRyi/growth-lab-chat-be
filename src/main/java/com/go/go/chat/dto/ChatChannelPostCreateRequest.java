package com.go.go.chat.dto;

import com.go.go.chat.enums.ChatChannelPostStatus;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.go.go.chat.contract.ChatPostCategory;

@RequireContentOrAttachment
public record ChatChannelPostCreateRequest(
        @NotNull UUID clientPostId,
        String title,
        ChatPostCategory postCategory,
        String content,
        List<UUID> attachmentIds,
        List<UUID> mentionedAccountIds,
        Boolean mentionAll,
        String contentHtml,
        ChatChannelPostStatus publicationStatus,
        Instant scheduledAt,
        String scheduleTimezone) implements RequireContentOrAttachment.ContentOrAttachmentAware {

    public ChatChannelPostCreateRequest(
            UUID clientPostId, String title, ChatPostCategory postCategory, String content) {
        this(clientPostId, title, postCategory, content, null, null, null, null, null, null, null);
    }

    public ChatChannelPostCreateRequest(
            UUID clientPostId,
            String title,
            ChatPostCategory postCategory,
            String content,
            List<UUID> attachmentIds,
            List<UUID> mentionedAccountIds,
            Boolean mentionAll) {
        this(clientPostId, title, postCategory, content, attachmentIds, mentionedAccountIds, mentionAll, null, null, null, null);
    }

    public ChatChannelPostCreateRequest(
            UUID clientPostId,
            String title,
            ChatPostCategory postCategory,
            String content,
            List<UUID> attachmentIds,
            List<UUID> mentionedAccountIds,
            Boolean mentionAll,
            String contentHtml) {
        this(clientPostId, title, postCategory, content, attachmentIds, mentionedAccountIds, mentionAll, contentHtml, null, null, null);
    }

    @JsonIgnore
    public boolean isMentionAllEnabled() {
        return Boolean.TRUE.equals(mentionAll);
    }
}
