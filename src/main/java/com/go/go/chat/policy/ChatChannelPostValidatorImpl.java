package com.go.go.chat.policy;

import com.go.go.chat.contract.ChatPostCategory;
import com.go.go.common.ErrorCode;
import com.go.go.exception.AppException;
import com.go.go.exception.FieldValidationException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Validation and cursor-encoding policy for Channel posts, comments, titles, and pagination
 * ({@code F05}). Counts string length in Unicode code points so multi-byte emojis count accurately.
 */
@Component
public class ChatChannelPostValidatorImpl implements ChatChannelPostValidator {

    private static final int MAX_TITLE_CODE_POINTS = 200;
    private static final int MAX_CONTENT_CODE_POINTS = 5000;
    private static final int MAX_SEARCH_QUERY_CODE_POINTS = 100;
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;

    public record PostCursor(Instant createdAt, UUID postId) {
    }

    @Override
    public String validateAndNormalizeContent(String rawContent) {
        if (rawContent == null) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Post content is required");
        }
        String trimmed = rawContent.trim();
        if (trimmed.isEmpty()) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Post content must not be blank");
        }
        rejectNulBytes(trimmed, "Post content must not contain NUL bytes");
        if (trimmed.codePointCount(0, trimmed.length()) > MAX_CONTENT_CODE_POINTS) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Post content must not exceed 5000 characters");
        }
        return trimmed;
    }

    @Override
    public String validateAndNormalizeOptionalContent(String rawContent) {
        if (rawContent == null) {
            return null;
        }
        String trimmed = rawContent.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        rejectNulBytes(trimmed, "Post content must not contain NUL bytes");
        if (trimmed.codePointCount(0, trimmed.length()) > MAX_CONTENT_CODE_POINTS) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Post content must not exceed 5000 characters");
        }
        return trimmed;
    }

    @Override
    public String validateAndNormalizeOptionalComment(String rawComment) {
        if (rawComment == null) {
            return null;
        }
        String trimmed = rawComment.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        rejectNulBytes(trimmed, "Share comment must not contain NUL bytes");
        if (trimmed.codePointCount(0, trimmed.length()) > MAX_CONTENT_CODE_POINTS) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Share comment must not exceed 5000 characters");
        }
        return trimmed;
    }

    @Override
    public ValidatedPostFields validatePostFields(String rawTitle, ChatPostCategory rawCategory) {
        String normalizedTitle = null;
        if (rawTitle != null) {
            String trimmed = rawTitle.trim();
            if (!trimmed.isEmpty()) {
                rejectNulBytes(trimmed, "Post title must not contain NUL bytes");
                if (trimmed.codePointCount(0, trimmed.length()) > MAX_TITLE_CODE_POINTS) {
                    throw new AppException(
                            ErrorCode.VALIDATION_FAILED, "Post title must not exceed 200 characters");
                }
                normalizedTitle = trimmed;
            }
        }
        ChatPostCategory category = rawCategory != null ? rawCategory : ChatPostCategory.GENERAL;
        return new ValidatedPostFields(normalizedTitle, category);
    }

    @Override
    public int validateAndResolvePageSize(Integer requestedSize) {
        if (requestedSize == null) {
            return DEFAULT_PAGE_SIZE;
        }
        if (requestedSize < 1 || requestedSize > MAX_PAGE_SIZE) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Page size must be between 1 and 50");
        }
        return requestedSize;
    }

    @Override
    public String validateAndNormalizeSearchQuery(String rawQuery) {
        String trimmed = rawQuery == null ? "" : rawQuery.trim();
        if (trimmed.isEmpty()) {
            throw new FieldValidationException("q", "Search query must not be blank");
        }
        if (trimmed.indexOf('\u0000') >= 0) {
            throw new FieldValidationException("q", "Search query must not contain NUL bytes");
        }
        if (trimmed.codePointCount(0, trimmed.length()) > MAX_SEARCH_QUERY_CODE_POINTS) {
            throw new FieldValidationException(
                    "q", "Search query must be at most " + MAX_SEARCH_QUERY_CODE_POINTS + " characters");
        }
        return trimmed;
    }

    @Override
    public int validateAndResolveSearchLimit(Integer requestedLimit) {
        if (requestedLimit == null) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.max(1, Math.min(requestedLimit, MAX_PAGE_SIZE));
    }

    public String encodeCursor(Instant createdAt, UUID postId) {
        String raw = createdAt.toString() + "|" + postId;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public PostCursor decodeCursor(String rawCursor) {
        if (!StringUtils.hasText(rawCursor)) {
            return null;
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(rawCursor.trim());
            String value = new String(decoded, StandardCharsets.UTF_8);
            int separator = value.indexOf('|');
            if (separator <= 0 || separator >= value.length() - 1) {
                throw new AppException(ErrorCode.VALIDATION_FAILED, "Invalid post cursor");
            }
            Instant createdAt = Instant.parse(value.substring(0, separator));
            UUID postId = UUID.fromString(value.substring(separator + 1));
            return new PostCursor(createdAt, postId);
        } catch (IllegalArgumentException | DateTimeParseException ex) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Invalid post cursor", ex);
        }
    }

    private static void rejectNulBytes(String value, String message) {
        if (value.indexOf('\u0000') >= 0) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, message);
        }
    }
}
