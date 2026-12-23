package com.go.go.chat.controller;

import com.go.go.chat.dto.ChatTypingRequest;
import com.go.go.chat.service.ChatTypingService;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

/** Handles ephemeral STOMP typing indicators backed by Redis TTL and lifecycle cleanup ({@code GOP-45}). */
@Controller
@RequiredArgsConstructor
public class ChatTypingController {

    private final ChatTypingService chatTypingService;

    @MessageMapping("/chat.typing")
    public void handleTyping(@Payload(required = false) ChatTypingRequest typingRequest, Principal principal) {
        if (principal == null || typingRequest == null || typingRequest.roomId() == null) {
            return;
        }
        UUID callerAccountId;
        try {
            callerAccountId = UUID.fromString(principal.getName());
        } catch (IllegalArgumentException ex) {
            return;
        }
        chatTypingService.handleTyping(typingRequest.roomId(), callerAccountId, typingRequest.typing());
    }
}
