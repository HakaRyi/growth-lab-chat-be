package com.go.go.chat.service;

import com.go.go.chat.dto.ChatReadStateResponse;
import com.go.go.chat.dto.ChatReadStateUpdateRequest;
import java.util.UUID;

/** Service contract for monotonically advancing a participant's room read watermark. */
public interface ChatReadStateService {

    ChatReadStateResponse updateReadState(UUID roomId, UUID callerAccountId, ChatReadStateUpdateRequest request);
}
