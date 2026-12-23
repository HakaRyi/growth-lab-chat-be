package com.go.go.chat.dto;

import com.go.go.chat.enums.ChatRoomStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ChatGroupDetailResponse(
        UUID roomId,
        String roomType,
        UUID projectId,
        boolean defaultGroup,
        ChatRoomStatus status,
        String name,
        String description,
        boolean requireApproval,
        long lastSeq,
        long lastReadSeq,
        long unreadCount,
        Instant archivedAt,
        UUID createdBy,
        Instant createdAt,
        List<ChatRoomMemberResponse> members,
        boolean muted,
        UUID avatarAttachmentId,
        String avatarUrl) {

    public ChatGroupDetailResponse(
            UUID roomId,
            String roomType,
            UUID projectId,
            boolean defaultGroup,
            ChatRoomStatus status,
            String name,
            String description,
            boolean requireApproval,
            long lastSeq,
            long lastReadSeq,
            long unreadCount,
            Instant archivedAt,
            UUID createdBy,
            Instant createdAt,
            List<ChatRoomMemberResponse> members) {
        this(
                roomId,
                roomType,
                projectId,
                defaultGroup,
                status,
                name,
                description,
                requireApproval,
                lastSeq,
                lastReadSeq,
                unreadCount,
                archivedAt,
                createdBy,
                createdAt,
                members,
                false,
                null,
                null);
    }

    public ChatGroupDetailResponse(
            UUID roomId,
            String roomType,
            UUID projectId,
            boolean defaultGroup,
            ChatRoomStatus status,
            String name,
            String description,
            boolean requireApproval,
            long lastSeq,
            long lastReadSeq,
            long unreadCount,
            Instant archivedAt,
            UUID createdBy,
            Instant createdAt,
            List<ChatRoomMemberResponse> members,
            boolean muted) {
        this(
                roomId,
                roomType,
                projectId,
                defaultGroup,
                status,
                name,
                description,
                requireApproval,
                lastSeq,
                lastReadSeq,
                unreadCount,
                archivedAt,
                createdBy,
                createdAt,
                members,
                muted,
                null,
                null);
    }
}
