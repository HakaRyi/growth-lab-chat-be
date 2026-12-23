package com.go.go.chat;

import com.go.go.chat.contract.ChatRoomSummaryResponse;
import com.go.go.chat.contract.ChatUnreadSummaryResponse;
import java.util.Optional;
import java.util.UUID;

public interface ChatRoomQueryService {

    Optional<ChatRoomSummaryResponse> findRoomSummary(UUID roomId, UUID callerAccountId);

    ChatUnreadSummaryResponse getUnreadSummary(UUID callerAccountId);

    long countActiveRoomsByProject(UUID projectId);
}
