package com.go.go.chat.contract;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Resolves viewer-scoped previews for shared channel posts. */
public interface ChatChannelPostPreviewQuery {

    Map<UUID, ChatSharedPostPreviewResponse> resolvePreviews(Set<UUID> postIds, UUID viewerAccountId);
}
