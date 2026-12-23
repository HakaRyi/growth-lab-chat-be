package com.go.go.chat.dto;

import java.util.UUID;

/** Safe metadata returned when a signed-in user opens a shared Group Chat invite link. */
public record ChatGroupJoinPreviewResponse(
        UUID roomId,
        UUID projectId,
        String name,
        String description,
        int memberCount,
        boolean requireApproval,
        boolean archived,
        boolean defaultGroup,
        String membershipStatus,
        String avatarUrl) {

    public ChatGroupJoinPreviewResponse(
            UUID roomId,
            UUID projectId,
            String name,
            String description,
            int memberCount,
            boolean requireApproval,
            boolean archived,
            boolean defaultGroup,
            String membershipStatus) {
        this(roomId, projectId, name, description, memberCount, requireApproval, archived, defaultGroup, membershipStatus, null);
    }
}
