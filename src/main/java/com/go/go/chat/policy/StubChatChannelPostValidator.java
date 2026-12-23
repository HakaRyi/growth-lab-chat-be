package com.go.go.chat.policy;

import com.go.go.chat.contract.ChatPostCategory;

/**
 * Fallback bean for {@link ChatChannelPostValidator} kept only as a plain reference stub
 * now that {@link ChatChannelPostValidatorImpl} provides the active validator bean.
 */
public class StubChatChannelPostValidator implements ChatChannelPostValidator {

    @Override
    public String validateAndNormalizeContent(String rawContent) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public String validateAndNormalizeOptionalContent(String rawContent) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public String validateAndNormalizeOptionalComment(String rawComment) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public ValidatedPostFields validatePostFields(String rawTitle, ChatPostCategory rawCategory) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public int validateAndResolvePageSize(Integer requestedSize) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public String validateAndNormalizeSearchQuery(String rawQuery) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public int validateAndResolveSearchLimit(Integer requestedLimit) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }
}
