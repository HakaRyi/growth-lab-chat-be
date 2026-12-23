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
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Service;

/**
 * Fallback bean for {@link ChatAttachmentService} until Phase 2.0-B merges the AWS S3
 * implementation ({@code ChatAttachmentServiceImpl}).
 */
@Service
@Fallback
public class StubChatAttachmentService implements ChatAttachmentService {

    @Override
    public AttachmentPresignResponse presignUpload(
            UUID roomId, UUID callerAccountId, AttachmentPresignRequest request) {
        throw new UnsupportedOperationException("S3 attachment service is not enabled yet");
    }

    @Override
    public AttachmentUrlResponse createDownloadUrl(UUID roomId, UUID attachmentId, UUID callerAccountId) {
        throw new UnsupportedOperationException("S3 attachment service is not enabled yet");
    }

    @Override
    public List<ChatRoomAttachmentItemResponse> listRoomAttachments(
            UUID roomId,
            UUID callerAccountId,
            ChatAttachmentMediaKind mediaKind,
            Integer limit,
            Instant beforeAttachedAt) {
        return List.of();
    }

    @Override
    public void deletePendingAttachment(UUID roomId, UUID attachmentId, UUID callerAccountId) {
        throw new UnsupportedOperationException("S3 attachment service is not enabled yet");
    }

    @Override
    public List<ChatAttachmentSummaryResponse> attachToTarget(
            UUID roomId,
            UUID callerAccountId,
            ChatAttachmentTargetType targetType,
            UUID targetId,
            List<UUID> attachmentIds) {
        if (attachmentIds != null && !attachmentIds.isEmpty()) {
            throw new UnsupportedOperationException("S3 attachment service is not enabled yet");
        }
        return List.of();
    }

    @Override
    public void markDeletedByTarget(ChatAttachmentTargetType targetType, UUID targetId) {
        // No-op until Phase 2.0-B merges the AWS S3 implementation.
    }

    @Override
    public Map<UUID, List<ChatAttachmentSummaryResponse>> findSummariesByTargets(
            ChatAttachmentTargetType targetType, Collection<UUID> targetIds) {
        return Map.of();
    }

    @Override
    public ChatAttachmentSummaryResponse attachGroupAvatar(UUID roomId, UUID callerAccountId, UUID attachmentId) {
        throw new UnsupportedOperationException("S3 attachment service is not enabled yet");
    }

    @Override
    public ChatAttachmentSummaryResponse attachRoomWallpaper(UUID roomId, UUID callerAccountId, UUID attachmentId) {
        throw new UnsupportedOperationException("S3 attachment service is not enabled yet");
    }

    @Override
    public Map<UUID, String> resolveAttachmentDownloadUrls(Collection<UUID> attachmentIds) {
        return Map.of();
    }
}
