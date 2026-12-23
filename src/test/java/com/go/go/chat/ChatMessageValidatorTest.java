package com.go.go.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.go.go.chat.policy.ChatMessageValidatorImpl;
import com.go.go.common.ErrorCode;
import com.go.go.exception.FieldValidationException;
import org.junit.jupiter.api.Test;

class ChatMessageValidatorTest {

    private final ChatMessageValidatorImpl validator = new ChatMessageValidatorImpl();

    @Test
    void validateAndNormalizeContent_trimsAndCountsEmojiByCodePoints() {
        String maxEmojiContent = "  " + "🚀".repeat(5000) + "\n";

        String normalized = validator.validateAndNormalizeContent(maxEmojiContent);

        assertThat(normalized).hasSize(10000);
        assertThat(normalized.codePointCount(0, normalized.length())).isEqualTo(5000);
    }

    @Test
    void validateAndNormalizeContent_rejectsTooLongNullBlankAndNulCharacter() {
        assertFieldError(() -> validator.validateAndNormalizeContent(null), "content");
        assertFieldError(() -> validator.validateAndNormalizeContent(""), "content");
        assertFieldError(() -> validator.validateAndNormalizeContent("   \t\n "), "content");
        assertFieldError(() -> validator.validateAndNormalizeContent("hello\u0000world"), "content");
        assertFieldError(() -> validator.validateAndNormalizeContent("🚀".repeat(5001)), "content");
    }

    @Test
    void validateAndNormalizeOptionalComment_allowsNullBlankValidAndRejectsInvalid() {
        assertThat(validator.validateAndNormalizeOptionalComment(null)).isNull();
        assertThat(validator.validateAndNormalizeOptionalComment("")).isNull();
        assertThat(validator.validateAndNormalizeOptionalComment("  \t\n ")).isNull();
        assertThat(validator.validateAndNormalizeOptionalComment("  Nice post 🚀  ")).isEqualTo("Nice post 🚀");

        assertFieldError(() -> validator.validateAndNormalizeOptionalComment("bad\u0000comment"), "comment");
        assertFieldError(() -> validator.validateAndNormalizeOptionalComment("🚀".repeat(5001)), "comment");
    }

    @Test
    void validateAndResolvePageLimit_enforcesBoundsAndCursorExclusivity() {
        assertThat(validator.validateAndResolvePageLimit(null, null, null)).isEqualTo(20);
        assertThat(validator.validateAndResolvePageLimit(1L, null, 1)).isEqualTo(1);
        assertThat(validator.validateAndResolvePageLimit(null, 0L, 50)).isEqualTo(50);

        assertFieldError(() -> validator.validateAndResolvePageLimit(10L, 5L, 20), "afterSeq");
        assertFieldError(() -> validator.validateAndResolvePageLimit(0L, null, 20), "beforeSeq");
        assertFieldError(() -> validator.validateAndResolvePageLimit(-1L, null, 20), "beforeSeq");
        assertFieldError(() -> validator.validateAndResolvePageLimit(null, -1L, 20), "afterSeq");
        assertFieldError(() -> validator.validateAndResolvePageLimit(null, null, 0), "limit");
        assertFieldError(() -> validator.validateAndResolvePageLimit(null, null, 51), "limit");
    }

    private static void assertFieldError(
            org.assertj.core.api.ThrowableAssert.ThrowingCallable action, String expectedField) {
        assertThatThrownBy(action)
                .isInstanceOf(FieldValidationException.class)
                .satisfies(ex -> {
                    FieldValidationException fve = (FieldValidationException) ex;
                    assertThat(fve.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                    assertThat(fve.getDetails()).containsKey(expectedField);
                });
    }
}
