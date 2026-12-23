package com.go.go.chat.service;

import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.dto.ChatRoomPageResponse;
import com.go.go.chat.dto.DirectMessageOpenRequest;
import com.go.go.chat.dto.DirectMessageRoomResponse;
import java.util.List;
import java.util.UUID;

/** Service contract for opening, listing, and searching 1:1 direct message and self-chat rooms. */
public interface DirectMessageService {

    record OpenDirectMessageResult(DirectMessageRoomResponse room, boolean created) {
    }

    OpenDirectMessageResult openOrCreateDirectMessage(UUID callerAccountId, DirectMessageOpenRequest request);

    ChatRoomPageResponse<DirectMessageRoomResponse> listDirectMessages(UUID callerAccountId, int page, int size);

    List<AccountSummary> searchDirectMessageTargets(UUID callerAccountId, String query, int limit);
}
