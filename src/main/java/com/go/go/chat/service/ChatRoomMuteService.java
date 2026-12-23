package com.go.go.chat.service;

import com.go.go.chat.dto.ChatRoomMuteResponse;
import java.util.UUID;

public interface ChatRoomMuteService {

    ChatRoomMuteResponse updateRoomMute(UUID roomId, UUID callerAccountId, boolean muted);
}
