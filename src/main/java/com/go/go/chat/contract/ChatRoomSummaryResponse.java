package com.go.go.chat.contract;

import java.time.Instant;
import java.util.UUID;

public record ChatRoomSummaryResponse(
        UUID roomId,
        String roomType,
        UUID projectId,
        boolean defaultChannel,
        String name,
        long lastSeq,
        long lastReadSeq,
        long unreadCount,
        boolean archived,
        Instant updatedAt,
        ChatRoomLastActivityResponse lastActivity,
        boolean muted,
        String avatarUrl) {

    public ChatRoomSummaryResponse(
            UUID roomId,
            String roomType,
            UUID projectId,
            boolean defaultChannel,
            String name,
            long lastSeq,
            long lastReadSeq,
            long unreadCount,
            boolean archived,
            Instant updatedAt,
            ChatRoomLastActivityResponse lastActivity) {
        this(
                roomId,
                roomType,
                projectId,
                defaultChannel,
                name,
                lastSeq,
                lastReadSeq,
                unreadCount,
                archived,
                updatedAt,
                lastActivity,
                false,
                null);
    }

    public ChatRoomSummaryResponse(
            UUID roomId,
            String roomType,
            UUID projectId,
            boolean defaultChannel,
            String name,
            long lastSeq,
            long lastReadSeq,
            long unreadCount,
            boolean archived,
            Instant updatedAt,
            ChatRoomLastActivityResponse lastActivity,
            boolean muted) {
        this(
                roomId,
                roomType,
                projectId,
                defaultChannel,
                name,
                lastSeq,
                lastReadSeq,
                unreadCount,
                archived,
                updatedAt,
                lastActivity,
                muted,
                null);
    }
}
