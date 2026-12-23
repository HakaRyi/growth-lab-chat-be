package com.go.go.chat.policy;

import com.go.go.chat.enums.ChatRoomType;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface ChatMessageValidator {

    String validateAndNormalizeContent(String rawContent);

    String validateAndNormalizeOptionalContent(String rawContent);

    String validateAndNormalizeOptionalComment(String rawComment);

    int validateAndResolvePageLimit(Long beforeSeq, Long afterSeq, Integer requestedLimit);

    List<UUID> validateAndNormalizeMentions(
            ChatRoomType roomType,
            UUID callerAccountId,
            List<UUID> rawMentionedAccountIds,
            boolean mentionAll,
            Set<UUID> activeMemberAccountIds);
}
