package com.go.go.chat.service;

import com.go.go.chat.dto.ChatRoomAppearanceResponse;
import com.go.go.chat.dto.UpdateChatRoomAppearanceRequest;
import java.util.UUID;

/** Manages shared wallpaper and bubble appearance settings for DM and Group chat rooms. */
public interface ChatRoomAppearanceService {

    ChatRoomAppearanceResponse getRoomAppearance(UUID roomId, UUID callerAccountId);

    ChatRoomAppearanceResponse updateRoomAppearance(
            UUID roomId, UUID callerAccountId, UpdateChatRoomAppearanceRequest request);

    ChatRoomAppearanceResponse resetRoomAppearance(UUID roomId, UUID callerAccountId);
}
