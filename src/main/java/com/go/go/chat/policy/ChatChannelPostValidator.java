package com.go.go.chat.policy;

import com.go.go.chat.contract.ChatPostCategory;

public interface ChatChannelPostValidator {

    String validateAndNormalizeContent(String rawContent);

    String validateAndNormalizeOptionalContent(String rawContent);

    String validateAndNormalizeOptionalComment(String rawComment);

    ValidatedPostFields validatePostFields(String rawTitle, ChatPostCategory rawCategory);

    int validateAndResolvePageSize(Integer requestedSize);

    String validateAndNormalizeSearchQuery(String rawQuery);

    int validateAndResolveSearchLimit(Integer requestedLimit);

    record ValidatedPostFields(String normalizedTitle, ChatPostCategory category) {
    }
}
