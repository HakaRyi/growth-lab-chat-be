package com.go.go.chat.service;

import com.go.go.chat.contract.ChatAttachmentSummaryResponse;
import com.go.go.chat.dto.AttachmentPresignRequest;
import com.go.go.chat.dto.AttachmentPresignResponse;
import com.go.go.chat.dto.AttachmentUrlResponse;
import com.go.go.chat.dto.ChatRoomAttachmentItemResponse;
import com.go.go.chat.enums.ChatAttachmentMediaKind;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface ChatAttachmentService {

    AttachmentPresignResponse presignUpload(UUID roomId, UUID callerAccountId, AttachmentPresignRequest request);

    AttachmentUrlResponse createDownloadUrl(UUID roomId, UUID attachmentId, UUID callerAccountId);

    default List<ChatRoomAttachmentItemResponse> listRoomAttachments(
            UUID roomId, UUID callerAccountId, ChatAttachmentMediaKind mediaKind, Integer limit) {
        return listRoomAttachments(roomId, callerAccountId, mediaKind, limit, null);
    }

    List<ChatRoomAttachmentItemResponse> listRoomAttachments(
            UUID roomId,
            UUID callerAccountId,
            ChatAttachmentMediaKind mediaKind,
            Integer limit,
            Instant beforeAttachedAt);

    void deletePendingAttachment(UUID roomId, UUID attachmentId, UUID callerAccountId);

    List<ChatAttachmentSummaryResponse> attachToTarget(
            UUID roomId,
            UUID callerAccountId,
            ChatAttachmentTargetType targetType,
            UUID targetId,
            List<UUID> attachmentIds);

    void markDeletedByTarget(ChatAttachmentTargetType targetType, UUID targetId);

    Map<UUID, List<ChatAttachmentSummaryResponse>> findSummariesByTargets(
            ChatAttachmentTargetType targetType, Collection<UUID> targetIds);

    ChatAttachmentSummaryResponse attachGroupAvatar(UUID roomId, UUID callerAccountId, UUID attachmentId);

    ChatAttachmentSummaryResponse attachRoomWallpaper(UUID roomId, UUID callerAccountId, UUID attachmentId);

    Map<UUID, String> resolveAttachmentDownloadUrls(Collection<UUID> attachmentIds);
}
