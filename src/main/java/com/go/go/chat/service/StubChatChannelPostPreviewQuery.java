package com.go.go.chat.service;

import com.go.go.chat.contract.ChatChannelPostPreviewQuery;
import com.go.go.chat.contract.ChatSharedPostPreviewResponse;
import com.go.go.chat.contract.SharedPostStatus;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Fallback stub for {@link ChatChannelPostPreviewQuery} retained for unit-test compatibility
 * now that {@link ChatChannelPostPreviewQueryImpl} provides the active Spring bean.
 */
public class StubChatChannelPostPreviewQuery implements ChatChannelPostPreviewQuery {

    @Override
    public Map<UUID, ChatSharedPostPreviewResponse> resolvePreviews(Set<UUID> postIds, UUID viewerAccountId) {
        if (postIds == null || postIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, ChatSharedPostPreviewResponse> previews = new HashMap<>();
        for (UUID postId : postIds) {
            if (postId != null) {
                previews.put(
                        postId,
                        new ChatSharedPostPreviewResponse(
                                postId, SharedPostStatus.UNAVAILABLE, null, null, null, null, null, null, null, null, null));
            }
        }
        return previews;
    }
}
