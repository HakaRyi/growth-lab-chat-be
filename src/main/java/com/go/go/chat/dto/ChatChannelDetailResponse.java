package com.go.go.chat.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ChatChannelDetailResponse(
        UUID roomId,
        String roomType,
        UUID projectId,
        boolean defaultChannel,
        String name,
        String description,
        boolean requireApproval,
        Instant archivedAt,
        UUID archivedBy,
        UUID createdBy,
        Instant createdAt,
        List<ChatRoomMemberResponse> members,
        boolean muted) {

    public ChatChannelDetailResponse(
            UUID roomId,
            String roomType,
            UUID projectId,
            boolean defaultChannel,
            String name,
            String description,
            boolean requireApproval,
            Instant archivedAt,
            UUID archivedBy,
            UUID createdBy,
            Instant createdAt,
            List<ChatRoomMemberResponse> members) {
        this(
                roomId,
                roomType,
                projectId,
                defaultChannel,
                name,
                description,
                requireApproval,
                archivedAt,
                archivedBy,
                createdBy,
                createdAt,
                members,
                false);
    }
}
