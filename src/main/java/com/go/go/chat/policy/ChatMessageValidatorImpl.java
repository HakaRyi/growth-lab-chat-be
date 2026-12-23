package com.go.go.chat.policy;

import com.go.go.chat.enums.ChatRoomType;
import com.go.go.exception.FieldValidationException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Validates and normalizes DM/Group message payloads, optional share comments, and cursor pagination parameters. */
@Component
public class ChatMessageValidatorImpl implements ChatMessageValidator {

    private static final int MAX_CONTENT_CODE_POINTS = 5000;
    private static final int DEFAULT_PAGE_LIMIT = 20;
    private static final int MIN_PAGE_LIMIT = 1;
    private static final int MAX_PAGE_LIMIT = 50;

    @Override
    public String validateAndNormalizeContent(String rawContent) {
        if (rawContent == null) {
            throw new FieldValidationException("content", "Message content is required");
        }
        if (rawContent.indexOf('\u0000') >= 0) {
            throw new FieldValidationException("content", "Message content must not contain NUL characters");
        }
        String trimmed = rawContent.trim();
        int codePoints = trimmed.codePointCount(0, trimmed.length());
        if (codePoints < 1 || codePoints > MAX_CONTENT_CODE_POINTS) {
            throw new FieldValidationException(
                    "content", "Message content must be between 1 and 5000 characters");
        }
        return trimmed;
    }

    @Override
    public String validateAndNormalizeOptionalContent(String rawContent) {
        if (rawContent == null) {
            return null;
        }
        if (rawContent.indexOf('\u0000') >= 0) {
            throw new FieldValidationException("content", "Message content must not contain NUL characters");
        }
        String trimmed = rawContent.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        int codePoints = trimmed.codePointCount(0, trimmed.length());
        if (codePoints > MAX_CONTENT_CODE_POINTS) {
            throw new FieldValidationException(
                    "content", "Message content must be between 1 and 5000 characters");
        }
        return trimmed;
    }

    @Override
    public String validateAndNormalizeOptionalComment(String rawComment) {
        if (rawComment == null) {
            return null;
        }
        if (rawComment.indexOf('\u0000') >= 0) {
            throw new FieldValidationException("comment", "Comment must not contain NUL characters");
        }
        String trimmed = rawComment.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        int codePoints = trimmed.codePointCount(0, trimmed.length());
        if (codePoints > MAX_CONTENT_CODE_POINTS) {
            throw new FieldValidationException(
                    "comment", "Comment must be at most 5000 characters");
        }
        return trimmed;
    }

    @Override
    public int validateAndResolvePageLimit(Long beforeSeq, Long afterSeq, Integer requestedLimit) {
        if (beforeSeq != null && afterSeq != null) {
            throw new FieldValidationException("afterSeq", "beforeSeq and afterSeq cannot be used together");
        }
        if (beforeSeq != null && beforeSeq <= 0) {
            throw new FieldValidationException("beforeSeq", "beforeSeq must be greater than 0");
        }
        if (afterSeq != null && afterSeq < 0) {
            throw new FieldValidationException("afterSeq", "afterSeq must be greater than or equal to 0");
        }
        int limit = requestedLimit == null ? DEFAULT_PAGE_LIMIT : requestedLimit;
        if (limit < MIN_PAGE_LIMIT || limit > MAX_PAGE_LIMIT) {
            throw new FieldValidationException("limit", "limit must be between 1 and 50");
        }
        return limit;
    }

    @Override
    public List<UUID> validateAndNormalizeMentions(
            ChatRoomType roomType,
            UUID callerAccountId,
            List<UUID> rawMentionedAccountIds,
            boolean mentionAll,
            Set<UUID> activeMemberAccountIds) {
        boolean hasIndividualMentions = rawMentionedAccountIds != null
                && rawMentionedAccountIds.stream().anyMatch(accountId -> accountId != null);

        if (roomType == ChatRoomType.DM) {
            if (mentionAll) {
                throw new FieldValidationException(
                        "mentionAll", "@all is not supported in direct message or self-chat rooms");
            }
            if (hasIndividualMentions) {
                throw new FieldValidationException(
                        "mentionedAccountIds",
                        "@mention is not supported in direct message or self-chat rooms");
            }
            return List.of();
        }

        if (!hasIndividualMentions) {
            return List.of();
        }

        Set<UUID> normalizedIds = new LinkedHashSet<>();
        for (UUID mentionedAccountId : rawMentionedAccountIds) {
            if (mentionedAccountId == null || mentionedAccountId.equals(callerAccountId)) {
                continue;
            }
            if (activeMemberAccountIds == null || !activeMemberAccountIds.contains(mentionedAccountId)) {
                throw new FieldValidationException(
                        "mentionedAccountIds",
                        "Mentioned account must be an active member of this room");
            }
            normalizedIds.add(mentionedAccountId);
        }
        return List.copyOf(normalizedIds);
    }
}
