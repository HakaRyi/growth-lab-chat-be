package com.go.go.chat.policy;

import com.go.go.chat.enums.ChatRoomType;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/**
 * Phase 0 fallback bean for {@link ChatMessageValidator} so Phase 1 branches can wire and boot
 * Spring context independently before the full validator implementation is merged.
 */
@Component
@ConditionalOnMissingBean(ChatMessageValidator.class)
public class StubChatMessageValidator implements ChatMessageValidator {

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
    public int validateAndResolvePageLimit(Long beforeSeq, Long afterSeq, Integer requestedLimit) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }

    @Override
    public List<UUID> validateAndNormalizeMentions(
            ChatRoomType roomType,
            UUID callerAccountId,
            List<UUID> rawMentionedAccountIds,
            boolean mentionAll,
            Set<UUID> activeMemberAccountIds) {
        throw new UnsupportedOperationException("Phase 1 implementation pending");
    }
}
