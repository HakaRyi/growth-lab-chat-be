package com.go.go.chat.service;

import com.go.go.chat.config.ChatMetrics;
import com.go.go.chat.dto.ChatRoomAppearanceResponse;
import com.go.go.chat.dto.UpdateChatRoomAppearanceRequest;
import com.go.go.chat.entities.ChatRoomAppearance;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import com.go.go.chat.enums.ChatBubbleMotion;
import com.go.go.chat.enums.ChatBubbleStyle;
import com.go.go.chat.enums.ChatEventType;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.enums.ChatSystemEventType;
import com.go.go.chat.enums.ChatWallpaperType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatRoomRepository;
import com.go.go.chat.websocket.ChatEventPayload;
import com.go.go.chat.websocket.ChatRealtimePublisher;
import com.go.go.common.ErrorCode;
import com.go.go.exception.AppException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

/** Implements shared room-level wallpaper and bubble appearance updates across DM and Group chats. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatRoomAppearanceServiceImpl implements ChatRoomAppearanceService {

    public static final Set<String> ALLOWED_PRESET_IDS = Set.of(
            "ocean-breeze",
            "sunset-glow",
            "forest-mist",
            "lavender-dusk",
            "sand-minimal",
            "midnight-aurora",
            "dot-grid",
            "rose-quartz");

    private static final int MIN_OVERLAY_OPACITY = 0;
    private static final int MAX_OVERLAY_OPACITY = 80;
    private static final int MIN_BLUR_PX = 0;
    private static final int MAX_BLUR_PX = 20;
    private static final Pattern HEX_COLOR_PATTERN = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    private final ChatAccessPolicy chatAccessPolicy;
    private final ChatRoomRepository chatRoomRepository;
    private final ChatMessageService chatMessageService;
    private final ObjectProvider<ChatAttachmentService> chatAttachmentServiceProvider;
    private final ObjectProvider<ChatRoomMetadataCacheService> roomMetadataCacheServiceProvider;
    private final ObjectProvider<ChatRealtimePublisher> chatRealtimePublisherProvider;
    private final ChatMetrics chatMetrics;

    @Override
    public ChatRoomAppearanceResponse getRoomAppearance(UUID roomId, UUID callerAccountId) {
        AuthorizedRoomContext roomContext = chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        ChatRoomDocument chatRoom = roomContext.room();
        requireSupportedRoomType(chatRoom);
        return toResponse(chatRoom.getId(), chatRoom.getAppearance());
    }

    @Override
    public ChatRoomAppearanceResponse updateRoomAppearance(
            UUID roomId, UUID callerAccountId, UpdateChatRoomAppearanceRequest request) {
        if (request == null || request.wallpaperType() == null) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Room appearance wallpaperType is required");
        }

        AuthorizedRoomContext roomContext = chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId);
        ChatRoomDocument chatRoom = roomContext.room();
        requireSupportedRoomType(chatRoom);

        int overlayOpacity = validateRange(
                request.wallpaperOverlayOpacity() != null ? request.wallpaperOverlayOpacity() : 0,
                MIN_OVERLAY_OPACITY,
                MAX_OVERLAY_OPACITY,
                "wallpaperOverlayOpacity must be between 0 and 80");
        int blurPx = validateRange(
                request.wallpaperBlurPx() != null ? request.wallpaperBlurPx() : 0,
                MIN_BLUR_PX,
                MAX_BLUR_PX,
                "wallpaperBlurPx must be between 0 and 20");
        ChatBubbleStyle bubbleStyle =
                request.bubbleStyle() != null ? request.bubbleStyle() : ChatBubbleStyle.SOLID;
        ChatBubbleMotion bubbleMotion =
                request.bubbleMotion() != null ? request.bubbleMotion() : ChatBubbleMotion.SLIDE;

        ChatRoomAppearance existingAppearance = chatRoom.getAppearance();
        UUID previousAttachmentId =
                existingAppearance != null ? existingAppearance.getWallpaperAttachmentId() : null;

        ChatRoomAppearance nextAppearance = new ChatRoomAppearance();
        nextAppearance.setWallpaperType(request.wallpaperType());
        nextAppearance.setBubbleStyle(bubbleStyle);
        nextAppearance.setBubbleMotion(bubbleMotion);

        boolean shouldRemovePreviousAttachment = false;
        switch (request.wallpaperType()) {
            case NONE -> {
                nextAppearance.setWallpaperPresetId(null);
                nextAppearance.setWallpaperAttachmentId(null);
                nextAppearance.setDerivedAccentColor(null);
                nextAppearance.setWallpaperIsDark(false);
                nextAppearance.setWallpaperOverlayOpacity(0);
                nextAppearance.setWallpaperBlurPx(0);
                shouldRemovePreviousAttachment = previousAttachmentId != null;
            }
            case PRESET -> {
                String normalizedPresetId = request.wallpaperPresetId() == null
                        ? ""
                        : request.wallpaperPresetId().trim().toLowerCase(Locale.ROOT);
                if (!ALLOWED_PRESET_IDS.contains(normalizedPresetId)) {
                    throw new AppException(
                            ErrorCode.VALIDATION_FAILED, "Unsupported wallpaper preset identifier");
                }
                nextAppearance.setWallpaperPresetId(normalizedPresetId);
                nextAppearance.setWallpaperAttachmentId(null);
                nextAppearance.setDerivedAccentColor(null);
                nextAppearance.setWallpaperIsDark(false);
                nextAppearance.setWallpaperOverlayOpacity(overlayOpacity);
                nextAppearance.setWallpaperBlurPx(blurPx);
                shouldRemovePreviousAttachment = previousAttachmentId != null;
            }
            case CUSTOM -> {
                UUID requestedAttachmentId = request.wallpaperAttachmentId();
                if (requestedAttachmentId == null) {
                    throw new AppException(
                            ErrorCode.VALIDATION_FAILED,
                            "wallpaperAttachmentId is required for custom wallpaper");
                }
                String normalizedAccentColor = normalizeAccentColor(request.derivedAccentColor());
                boolean isKeepingExistingWallpaper = Objects.equals(previousAttachmentId, requestedAttachmentId);
                if (!isKeepingExistingWallpaper) {
                    ChatAttachmentService attachmentService = chatAttachmentServiceProvider.getIfAvailable();
                    if (attachmentService == null) {
                        throw new AppException(
                                ErrorCode.INTERNAL_SERVER_ERROR, "Wallpaper upload storage is not enabled");
                    }
                    attachmentService.attachRoomWallpaper(roomId, callerAccountId, requestedAttachmentId);
                }
                nextAppearance.setWallpaperPresetId(null);
                nextAppearance.setWallpaperAttachmentId(requestedAttachmentId);
                nextAppearance.setDerivedAccentColor(normalizedAccentColor);
                nextAppearance.setWallpaperIsDark(Boolean.TRUE.equals(request.wallpaperIsDark()));
                nextAppearance.setWallpaperOverlayOpacity(overlayOpacity);
                nextAppearance.setWallpaperBlurPx(blurPx);
            }
        }

        Instant now = Instant.now();
        nextAppearance.setUpdatedByAccountId(callerAccountId);
        nextAppearance.setUpdatedAt(now);

        chatRoom.setAppearance(nextAppearance);
        chatRoom.setUpdatedAt(now);
        saveRoomWithMetrics(chatRoom, "room_appearance_update");

        if (shouldRemovePreviousAttachment) {
            removeExistingWallpaperAttachment(roomId);
        }
        invalidateRoomCache(roomId);

        ChatRoomAppearanceResponse response = toResponse(roomId, nextAppearance);
        chatMessageService.recordSystemEvent(
                roomId,
                chatRoom.getProjectId(),
                callerAccountId,
                ChatSystemEventType.ROOM_APPEARANCE_UPDATED,
                null,
                now);
        publishRoomAppearanceUpdate(roomId, chatRoom.getProjectId(), now, response);
        return response;
    }

    @Override
    public ChatRoomAppearanceResponse resetRoomAppearance(UUID roomId, UUID callerAccountId) {
        AuthorizedRoomContext roomContext = chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId);
        ChatRoomDocument chatRoom = roomContext.room();
        requireSupportedRoomType(chatRoom);

        ChatRoomAppearance existingAppearance = chatRoom.getAppearance();
        if (existingAppearance == null) {
            return ChatRoomAppearanceResponse.defaultFor(roomId);
        }

        boolean hadCustomAttachment = existingAppearance.getWallpaperAttachmentId() != null;
        Instant now = Instant.now();
        chatRoom.setAppearance(null);
        chatRoom.setUpdatedAt(now);
        saveRoomWithMetrics(chatRoom, "room_appearance_reset");

        if (hadCustomAttachment) {
            removeExistingWallpaperAttachment(roomId);
        }
        invalidateRoomCache(roomId);

        ChatRoomAppearanceResponse response = ChatRoomAppearanceResponse.defaultFor(roomId);
        chatMessageService.recordSystemEvent(
                roomId,
                chatRoom.getProjectId(),
                callerAccountId,
                ChatSystemEventType.ROOM_APPEARANCE_RESET,
                null,
                now);
        publishRoomAppearanceUpdate(roomId, chatRoom.getProjectId(), now, response);
        return response;
    }

    private void requireSupportedRoomType(ChatRoomDocument chatRoom) {
        if (chatRoom.getRoomType() == ChatRoomType.CHANNEL) {
            throw new AppException(
                    ErrorCode.VALIDATION_FAILED,
                    "Room appearance is only supported for direct messages and group chats");
        }
    }

    private int validateRange(int value, int min, int max, String message) {
        if (value < min || value > max) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, message);
        }
        return value;
    }

    private String normalizeAccentColor(String rawColor) {
        if (rawColor == null || rawColor.isBlank()) {
            return null;
        }
        String trimmed = rawColor.trim();
        if (!HEX_COLOR_PATTERN.matcher(trimmed).matches()) {
            throw new AppException(
                    ErrorCode.VALIDATION_FAILED, "derivedAccentColor must be a valid 6-digit hex color");
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    private void saveRoomWithMetrics(ChatRoomDocument chatRoom, String operation) {
        try {
            chatRoomRepository.save(chatRoom);
        } catch (DataAccessException ex) {
            chatMetrics.incrementDbWriteError(operation);
            throw ex;
        }
    }

    private void removeExistingWallpaperAttachment(UUID roomId) {
        ChatAttachmentService attachmentService = chatAttachmentServiceProvider.getIfAvailable();
        if (attachmentService == null) {
            return;
        }
        try {
            attachmentService.markDeletedByTarget(ChatAttachmentTargetType.ROOM_WALLPAPER, roomId);
        } catch (RuntimeException ex) {
            log.warn("Failed to mark previous room wallpaper attachment deleted for roomId={}", roomId, ex);
        }
    }

    private void invalidateRoomCache(UUID roomId) {
        ChatRoomMetadataCacheService cacheService = roomMetadataCacheServiceProvider.getIfAvailable();
        if (cacheService != null) {
            cacheService.invalidate(roomId);
        }
    }

    private ChatRoomAppearanceResponse toResponse(UUID roomId, ChatRoomAppearance appearance) {
        if (appearance == null) {
            return ChatRoomAppearanceResponse.defaultFor(roomId);
        }
        String wallpaperUrl = null;
        UUID attachmentId = appearance.getWallpaperAttachmentId();
        if (appearance.getWallpaperType() == ChatWallpaperType.CUSTOM && attachmentId != null) {
            ChatAttachmentService attachmentService = chatAttachmentServiceProvider.getIfAvailable();
            if (attachmentService != null) {
                Map<UUID, String> downloadUrlsById =
                        attachmentService.resolveAttachmentDownloadUrls(List.of(attachmentId));
                wallpaperUrl = downloadUrlsById.get(attachmentId);
            }
        }
        return new ChatRoomAppearanceResponse(
                roomId,
                appearance.getWallpaperType() != null ? appearance.getWallpaperType() : ChatWallpaperType.NONE,
                appearance.getWallpaperPresetId(),
                attachmentId,
                wallpaperUrl,
                appearance.getDerivedAccentColor(),
                Boolean.TRUE.equals(appearance.getWallpaperIsDark()),
                appearance.getWallpaperOverlayOpacity(),
                appearance.getWallpaperBlurPx(),
                appearance.getBubbleStyle() != null ? appearance.getBubbleStyle() : ChatBubbleStyle.SOLID,
                appearance.getBubbleMotion() != null ? appearance.getBubbleMotion() : ChatBubbleMotion.SLIDE,
                appearance.getUpdatedByAccountId(),
                appearance.getUpdatedAt());
    }

    private void publishRoomAppearanceUpdate(
            UUID roomId, UUID projectId, Instant occurredAt, ChatRoomAppearanceResponse response) {
        ChatRealtimePublisher realtimePublisher = chatRealtimePublisherProvider.getIfAvailable();
        if (realtimePublisher == null) {
            return;
        }
        try {
            realtimePublisher.publishToRoom(
                    roomId,
                    projectId,
                    new ChatEventPayload(
                            ChatEventType.ROOM_APPEARANCE_UPDATED,
                            roomId,
                            projectId,
                            occurredAt,
                            response));
        } catch (RuntimeException ex) {
            log.warn("Failed to push ROOM_APPEARANCE_UPDATED for roomId={}", roomId, ex);
            chatMetrics.incrementWsBroadcastError(ChatEventType.ROOM_APPEARANCE_UPDATED.name());
        }
    }
}
