package com.go.go.chat.service;

import com.go.go.chat.dto.ChatAccountPresenceResponse;
import com.go.go.chat.dto.ChatMyPresenceSettingsResponse;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Manages multi-device account Presence, Heartbeat/TTL, Last Seen, and visibility policy. */
public interface ChatPresenceService {

    void handleSessionConnected(UUID accountId, String sessionId);

    void handleHeartbeat(UUID accountId, String sessionId);

    void handleSessionDisconnected(UUID accountId, String sessionId);

    void sweepExpiredSessions();

    List<ChatAccountPresenceResponse> getVisiblePresence(UUID viewerAccountId, Collection<UUID> targetAccountIds);

    ChatMyPresenceSettingsResponse getMyPresenceSettings(UUID callerAccountId);

    ChatMyPresenceSettingsResponse updateMyPresenceSettings(UUID callerAccountId, boolean hidden);
}
