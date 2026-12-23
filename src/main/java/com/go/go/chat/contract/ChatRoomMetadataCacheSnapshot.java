package com.go.go.chat.contract;

import com.go.go.chat.enums.ChatRoomStatus;
import com.go.go.chat.enums.ChatRoomType;
import java.time.Instant;
import java.util.UUID;

/**
 * Non-authoritative cached metadata snapshot for a Chat room or Channel ({@code GOP-62 AC-08}).
 *
 * <p>Membership, roles, and access permissions are intentionally excluded and must always be
 * verified against authoritative MongoDB/PostgreSQL stores ({@code GOP-62 AC-09}).
 */
public record ChatRoomMetadataCacheSnapshot(
        UUID roomId,
        ChatRoomType roomType,
        UUID projectId,
        boolean defaultRoom,
        ChatRoomStatus status,
        String name,
        String description,
        boolean requireApproval,
        boolean archived,
        Instant updatedAt,
        Instant cachedAt,
        UUID avatarAttachmentId,
        String avatarUrl) {

    public ChatRoomMetadataCacheSnapshot(
            UUID roomId,
            ChatRoomType roomType,
            UUID projectId,
            boolean defaultRoom,
            ChatRoomStatus status,
            String name,
            String description,
            boolean requireApproval,
            boolean archived,
            Instant updatedAt,
            Instant cachedAt) {
        this(
                roomId,
                roomType,
                projectId,
                defaultRoom,
                status,
                name,
                description,
                requireApproval,
                archived,
                updatedAt,
                cachedAt,
                null,
                null);
    }
}
