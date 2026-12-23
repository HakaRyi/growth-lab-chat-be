package com.go.go.chat.dto;

import com.go.go.auth.contract.AccountQueryService.AccountSummary;
import com.go.go.chat.contract.ChatRoomLastActivityResponse;
import java.time.Instant;
import java.util.UUID;

public record DirectMessageRoomResponse(
        UUID roomId,
        String roomType,
        boolean isSelfChat,
        String directKey,
        AccountSummary peerAccount,
        long lastSeq,
        long lastReadSeq,
        long peerLastReadSeq,
        long unreadCount,
        Instant createdAt,
        Instant updatedAt,
        ChatRoomLastActivityResponse lastActivity,
        boolean muted) {

    public DirectMessageRoomResponse(
            UUID roomId,
            String roomType,
            boolean isSelfChat,
            String directKey,
            AccountSummary peerAccount,
            long lastSeq,
            long lastReadSeq,
            long peerLastReadSeq,
            long unreadCount,
            Instant createdAt,
            Instant updatedAt,
            ChatRoomLastActivityResponse lastActivity) {
        this(
                roomId,
                roomType,
                isSelfChat,
                directKey,
                peerAccount,
                lastSeq,
                lastReadSeq,
                peerLastReadSeq,
                unreadCount,
                createdAt,
                updatedAt,
                lastActivity,
                false);
    }
}
