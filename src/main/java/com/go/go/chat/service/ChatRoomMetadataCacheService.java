package com.go.go.chat.service;

import com.go.go.chat.contract.ChatRoomMetadataCacheSnapshot;
import com.go.go.chat.entities.ChatRoomDocument;
import java.util.Optional;
import java.util.UUID;

/**
 * Cache manager for non-authoritative Chat room and channel metadata with TTL,
 * domain-event invalidation, and authoritative MongoDB fallback ({@code GOP-62 AC-06..AC-11}).
 */
public interface ChatRoomMetadataCacheService {

    Optional<ChatRoomMetadataCacheSnapshot> getOrLoad(UUID roomId);

    void put(ChatRoomDocument room);

    void invalidate(UUID roomId);

    /**
     * Enriches an already-authorized {@link ChatRoomDocument} with cached non-security display
     * metadata, preserving authoritative access, sequence, and membership fields from MongoDB.
     */
    default ChatRoomDocument loadWithCachedDisplayMetadata(ChatRoomDocument authoritativeRoom) {
        if (authoritativeRoom == null || authoritativeRoom.getId() == null) {
            return authoritativeRoom;
        }
        Optional<ChatRoomMetadataCacheSnapshot> snapshotOpt = getOrLoad(authoritativeRoom.getId());
        if (snapshotOpt.isEmpty()) {
            return authoritativeRoom;
        }
        ChatRoomMetadataCacheSnapshot cachedSnapshot = snapshotOpt.get();
        ChatRoomDocument mergedRoom = new ChatRoomDocument();
        mergedRoom.setId(authoritativeRoom.getId());
        mergedRoom.setRoomType(authoritativeRoom.getRoomType());
        mergedRoom.setProjectId(authoritativeRoom.getProjectId());
        mergedRoom.setDefault(authoritativeRoom.isDefault());
        mergedRoom.setStatus(
                cachedSnapshot.status() != null ? cachedSnapshot.status() : authoritativeRoom.getStatus());
        mergedRoom.setName(cachedSnapshot.name());
        mergedRoom.setNameKey(authoritativeRoom.getNameKey());
        mergedRoom.setDescription(cachedSnapshot.description());
        mergedRoom.setAvatarAttachmentId(cachedSnapshot.avatarAttachmentId());
        mergedRoom.setAvatarUrl(cachedSnapshot.avatarUrl());
        mergedRoom.setDirectKey(authoritativeRoom.getDirectKey());
        mergedRoom.setRequireApproval(cachedSnapshot.requireApproval());
        mergedRoom.setLastSeq(authoritativeRoom.getLastSeq());
        mergedRoom.setIdempotencyKey(authoritativeRoom.getIdempotencyKey());
        mergedRoom.setCreatedBy(authoritativeRoom.getCreatedBy());
        mergedRoom.setArchivedAt(authoritativeRoom.getArchivedAt());
        mergedRoom.setArchivedBy(authoritativeRoom.getArchivedBy());
        mergedRoom.setCreatedAt(authoritativeRoom.getCreatedAt());
        mergedRoom.setUpdatedAt(
                cachedSnapshot.updatedAt() != null ? cachedSnapshot.updatedAt() : authoritativeRoom.getUpdatedAt());
        mergedRoom.setLastActivity(authoritativeRoom.getLastActivity());
        mergedRoom.setAppearance(authoritativeRoom.getAppearance());
        return mergedRoom;
    }
}
