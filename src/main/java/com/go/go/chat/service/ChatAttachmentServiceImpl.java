package com.go.go.chat.service;

import com.go.go.chat.contract.ChatAttachmentSummaryResponse;
import com.go.go.chat.dto.AttachmentPresignRequest;
import com.go.go.chat.dto.AttachmentPresignResponse;
import com.go.go.chat.dto.AttachmentUrlResponse;
import com.go.go.chat.dto.ChatRoomAttachmentItemResponse;
import com.go.go.chat.entities.ChatAttachmentDocument;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.enums.ChatAttachmentMediaKind;
import com.go.go.chat.enums.ChatAttachmentStatus;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import com.go.go.chat.enums.ChatRateLimitAction;
import com.go.go.chat.enums.ChatRoomType;
import com.go.go.chat.policy.ChatAccessPolicy;
import com.go.go.chat.policy.ChatAccessPolicy.AuthorizedRoomContext;
import com.go.go.chat.repository.ChatAttachmentRepository;
import com.go.go.chat.repository.ChatMessageRepository;
import com.go.go.chat.storage.ChatAttachmentProperties;
import com.go.go.chat.storage.ChatMediaStorage;
import com.go.go.chat.storage.ChatMediaStorage.PresignedDownloadResult;
import com.go.go.chat.storage.ChatMediaStorage.PresignedUploadResult;
import com.go.go.chat.storage.ChatMediaStorage.StoredObjectMetadata;
import com.go.go.common.ErrorCode;
import com.go.go.exception.AppException;
import com.go.go.exception.BusinessConflictException;
import com.go.go.exception.ResourceNotFoundException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/** Implements AWS S3 presigned media lifecycle and authorization checks for Chat attachments. */
@Slf4j
@Service
@ConditionalOnBean(ChatMediaStorage.class)
public class ChatAttachmentServiceImpl implements ChatAttachmentService {

    public static final Duration PENDING_ATTACHMENT_TTL = Duration.ofHours(24);
    private static final int MAX_FILENAME_LENGTH = 255;
    private static final int MAGIC_HEADER_BYTES = 16;
    private static final int DEFAULT_ROOM_ATTACHMENT_LIMIT = 50;
    private static final int MAX_ROOM_ATTACHMENT_LIMIT = 100;
    private static final int MAX_CANDIDATE_ATTACHMENT_FETCH = 300;
    private static final long MAX_WALLPAPER_SIZE_BYTES = 5L * 1024L * 1024L;
    private static final Set<String> ALLOWED_WALLPAPER_CONTENT_TYPES =
            Set.of("image/jpeg", "image/png", "image/webp");

    private record MediaTypeRule(
            ChatAttachmentMediaKind mediaKind,
            String canonicalExtension,
            Set<String> allowedExtensions) {}

    private static final Map<String, MediaTypeRule> ALLOWED_MIME_RULES = Map.ofEntries(
            Map.entry("image/jpeg",
             new MediaTypeRule(ChatAttachmentMediaKind.IMAGE, "jpg", Set.of(".jpg", ".jpeg"))),
            Map.entry("image/png",
            new MediaTypeRule(ChatAttachmentMediaKind.IMAGE, "png", Set.of(".png"))),
            Map.entry("image/webp", 
            new MediaTypeRule(ChatAttachmentMediaKind.IMAGE, "webp", Set.of(".webp"))),
            Map.entry("image/gif", 
            new MediaTypeRule(ChatAttachmentMediaKind.IMAGE, "gif", Set.of(".gif"))),
            Map.entry("application/pdf", 
            new MediaTypeRule(ChatAttachmentMediaKind.DOCUMENT, "pdf", Set.of(".pdf"))),
            Map.entry("application/msword", 
            new MediaTypeRule(ChatAttachmentMediaKind.DOCUMENT, "doc", Set.of(".doc"))),
            Map.entry(
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    new MediaTypeRule(ChatAttachmentMediaKind.DOCUMENT, "docx", Set.of(".docx"))),
            Map.entry(
                    "application/vnd.ms-excel",
                    new MediaTypeRule(ChatAttachmentMediaKind.DOCUMENT, "xls", Set.of(".xls"))),
            Map.entry(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    new MediaTypeRule(ChatAttachmentMediaKind.DOCUMENT, "xlsx", Set.of(".xlsx"))),
            Map.entry(
                    "application/vnd.ms-powerpoint",
                    new MediaTypeRule(ChatAttachmentMediaKind.DOCUMENT, "ppt", Set.of(".ppt"))),
            Map.entry(
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                    new MediaTypeRule(ChatAttachmentMediaKind.DOCUMENT, "pptx", Set.of(".pptx"))),
            Map.entry("text/plain", new MediaTypeRule(ChatAttachmentMediaKind.DOCUMENT, "txt", Set.of(".txt"))),
            Map.entry("text/csv", new MediaTypeRule(ChatAttachmentMediaKind.DOCUMENT, "csv", Set.of(".csv"))),
            Map.entry("application/zip", new MediaTypeRule(ChatAttachmentMediaKind.DOCUMENT, "zip", Set.of(".zip"))),
            Map.entry(
                    "application/x-zip-compressed",
                    new MediaTypeRule(ChatAttachmentMediaKind.DOCUMENT, "zip", Set.of(".zip"))));

    private static final Set<String> BLOCKED_EXTENSIONS =
            Set.of(".svg", ".html", ".htm", ".exe", ".bat", ".sh", ".js");

    private final ChatAccessPolicy chatAccessPolicy;
    private final ChatAttachmentRepository chatAttachmentRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ChatMediaStorage chatMediaStorage;
    private final ChatAttachmentProperties chatAttachmentProperties;
    private final ObjectProvider<ChatRateLimitService> chatRateLimitServiceProvider;

    public ChatAttachmentServiceImpl(
            ChatAccessPolicy chatAccessPolicy,
            ChatAttachmentRepository chatAttachmentRepository,
            ChatMessageRepository chatMessageRepository,
            ChatMediaStorage chatMediaStorage,
            ChatAttachmentProperties chatAttachmentProperties) {
        this(
                chatAccessPolicy,
                chatAttachmentRepository,
                chatMessageRepository,
                chatMediaStorage,
                chatAttachmentProperties,
                null);
    }

    @Autowired
    public ChatAttachmentServiceImpl(
            ChatAccessPolicy chatAccessPolicy,
            ChatAttachmentRepository chatAttachmentRepository,
            ChatMessageRepository chatMessageRepository,
            ChatMediaStorage chatMediaStorage,
            ChatAttachmentProperties chatAttachmentProperties,
            ObjectProvider<ChatRateLimitService> chatRateLimitServiceProvider) {
        this.chatAccessPolicy = chatAccessPolicy;
        this.chatAttachmentRepository = chatAttachmentRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.chatMediaStorage = chatMediaStorage;
        this.chatAttachmentProperties = chatAttachmentProperties;
        this.chatRateLimitServiceProvider = chatRateLimitServiceProvider;
    }

    @Override
    public AttachmentPresignResponse presignUpload(
            UUID roomId, UUID callerAccountId, AttachmentPresignRequest request) {
        ChatRateLimitService.enforceIfAvailable(
                chatRateLimitServiceProvider, ChatRateLimitAction.ATTACHMENT_UPLOAD, callerAccountId);
        AuthorizedRoomContext roomContext = requireWritableAttachmentRoom(roomId, callerAccountId);
        if (request == null) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Attachment presign request is required");
        }

        String sanitizedFilename = sanitizeOriginalFilename(request.originalFilename());
        String normalizedMimeType = normalizeMimeType(request.contentType());
        validateNotBlockedExtension(sanitizedFilename);

        MediaTypeRule mediaTypeRule = ALLOWED_MIME_RULES.get(normalizedMimeType);
        if (mediaTypeRule == null) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED,
                    "Attachment content type is not allowed: " + normalizedMimeType);
        }
        validateExtensionMatchesMime(sanitizedFilename, normalizedMimeType, mediaTypeRule);

        long maxAllowedBytes = resolveMaxBytes(mediaTypeRule.mediaKind());
        if (request.sizeBytes() <= 0 || request.sizeBytes() > maxAllowedBytes) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_SIZE_EXCEEDED,
                    "Attachment size exceeds the allowed limit for " + mediaTypeRule.mediaKind());
        }

        Instant now = Instant.now();
        UUID attachmentId = UUID.randomUUID();
        String storageKey = buildStorageKey(roomId, attachmentId, mediaTypeRule.canonicalExtension(), now);

        ChatAttachmentDocument chatAttachment = new ChatAttachmentDocument();
        chatAttachment.setId(attachmentId);
        chatAttachment.setRoomId(roomId);
        chatAttachment.setProjectId(roomContext.room().getProjectId());
        chatAttachment.setUploaderAccountId(callerAccountId);
        chatAttachment.setStorageKey(storageKey);
        chatAttachment.setOriginalFilename(sanitizedFilename);
        chatAttachment.setContentType(normalizedMimeType);
        chatAttachment.setMediaKind(mediaTypeRule.mediaKind());
        chatAttachment.setSizeBytes(request.sizeBytes());
        chatAttachment.setStatus(ChatAttachmentStatus.PENDING);
        chatAttachment.setCreatedAt(now);
        chatAttachmentRepository.save(chatAttachment);

        PresignedUploadResult presignedUpload =
                chatMediaStorage.createPresignedPutUrl(storageKey, normalizedMimeType, request.sizeBytes());
        return new AttachmentPresignResponse(
                attachmentId, presignedUpload.uploadUrl(), storageKey, presignedUpload.expiresAt());
    }

    @Override
    public AttachmentUrlResponse createDownloadUrl(UUID roomId, UUID attachmentId, UUID callerAccountId) {
        AuthorizedRoomContext roomContext = chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        ChatAttachmentDocument chatAttachment = chatAttachmentRepository
                .findByIdAndRoomId(attachmentId, roomId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.ATTACHMENT_NOT_FOUND, "Chat attachment was not found"));

        if (chatAttachment.getStatus() == ChatAttachmentStatus.DELETED) {
            throw new ResourceNotFoundException(
                    ErrorCode.ATTACHMENT_NOT_FOUND, "Chat attachment is no longer available");
        }
        if (chatAttachment.getStatus() != ChatAttachmentStatus.ATTACHED) {
            throw new BusinessConflictException(
                    ErrorCode.ATTACHMENT_INVALID_STATE, "Chat attachment is not attached yet");
        }

        enforceMessageVisibilityIfApplicable(roomContext, chatAttachment, callerAccountId);

        boolean inlineDisposition = chatAttachment.getMediaKind() == ChatAttachmentMediaKind.IMAGE;
        PresignedDownloadResult presignedDownload = chatMediaStorage.createPresignedGetUrl(
                chatAttachment.getStorageKey(),
                chatAttachment.getOriginalFilename(),
                chatAttachment.getContentType(),
                inlineDisposition);
        return new AttachmentUrlResponse(
                chatAttachment.getId(), presignedDownload.downloadUrl(), presignedDownload.expiresAt());
    }

    @Override
    public List<ChatRoomAttachmentItemResponse> listRoomAttachments(
            UUID roomId,
            UUID callerAccountId,
            ChatAttachmentMediaKind mediaKind,
            Integer limit,
            Instant beforeAttachedAt) {
        AuthorizedRoomContext roomContext = chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        int effectiveLimit = normalizeAttachmentLimit(limit);
        int candidateLimit = Math.min(effectiveLimit * 3, MAX_CANDIDATE_ATTACHMENT_FETCH);
        Pageable pageRequest = PageRequest.of(0, candidateLimit);

        List<ChatAttachmentDocument> candidateAttachments = fetchCandidateRoomAttachments(
                roomId, mediaKind, beforeAttachedAt, pageRequest);

        if (candidateAttachments.isEmpty()) {
            return List.of();
        }

        List<UUID> targetMessageIds = candidateAttachments.stream()
                .map(ChatAttachmentDocument::getTargetId)
                .filter(targetId -> targetId != null)
                .distinct()
                .toList();
        if (targetMessageIds.isEmpty()) {
            return List.of();
        }

        Map<UUID, ChatMessageDocument> messagesById = new LinkedHashMap<>();
        for (ChatMessageDocument foundMessage : chatMessageRepository.findAllById(targetMessageIds)) {
            if (foundMessage != null && foundMessage.getId() != null && roomId.equals(foundMessage.getRoomId())) {
                messagesById.put(foundMessage.getId(), foundMessage);
            }
        }

        Long visibleFromSeq = roomContext.member() != null ? roomContext.member().getVisibleFromSeq() : null;
        List<ChatRoomAttachmentItemResponse> attachmentItems = new ArrayList<>(effectiveLimit);
        for (ChatAttachmentDocument chatAttachment : candidateAttachments) {
            if (attachmentItems.size() >= effectiveLimit) {
                break;
            }
            ChatMessageDocument sourceMessage = chatAttachment.getTargetId() != null
                    ? messagesById.get(chatAttachment.getTargetId())
                    : null;
            if (!isMessageVisibleToCaller(sourceMessage, visibleFromSeq, callerAccountId)) {
                continue;
            }

            String resolvedDownloadUrl = resolveInlineImageUrlSafely(chatAttachment);
            Instant displayTimestamp = chatAttachment.getAttachedAt() != null
                    ? chatAttachment.getAttachedAt()
                    : sourceMessage.getCreatedAt();
            attachmentItems.add(new ChatRoomAttachmentItemResponse(
                    chatAttachment.getId(),
                    sourceMessage.getId(),
                    sourceMessage.getSeq(),
                    sourceMessage.getSenderAccountId(),
                    chatAttachment.getOriginalFilename(),
                    chatAttachment.getContentType(),
                    chatAttachment.getMediaKind(),
                    chatAttachment.getSizeBytes(),
                    displayTimestamp,
                    resolvedDownloadUrl));
        }
        return attachmentItems;
    }

    @Override
    public void deletePendingAttachment(UUID roomId, UUID attachmentId, UUID callerAccountId) {
        chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        ChatAttachmentDocument chatAttachment = chatAttachmentRepository
                .findByIdAndRoomId(attachmentId, roomId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.ATTACHMENT_NOT_FOUND, "Chat attachment was not found"));

        if (!callerAccountId.equals(chatAttachment.getUploaderAccountId())
                || chatAttachment.getStatus() != ChatAttachmentStatus.PENDING) {
            throw new BusinessConflictException(
                    ErrorCode.ATTACHMENT_INVALID_STATE, "Only pending attachments owned by the caller can be deleted");
        }

        chatMediaStorage.deleteObject(chatAttachment.getStorageKey());
        chatAttachmentRepository.delete(chatAttachment);
    }

    @Override
    public List<ChatAttachmentSummaryResponse> attachToTarget(
            UUID roomId,
            UUID callerAccountId,
            ChatAttachmentTargetType targetType,
            UUID targetId,
            List<UUID> attachmentIds) {
        if (attachmentIds == null || attachmentIds.isEmpty()) {
            return List.of();
        }

        List<UUID> uniqueAttachmentIds = new ArrayList<>(new LinkedHashSet<>(attachmentIds));
        int maxCount = resolveMaxCount(targetType);
        if (uniqueAttachmentIds.size() > maxCount) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_SIZE_EXCEEDED,
                    "Too many attachments for " + targetType + ": max allowed is " + maxCount);
        }

        List<ChatAttachmentDocument> foundAttachments =
                chatAttachmentRepository.findByRoomIdAndIdIn(roomId, uniqueAttachmentIds);
        if (foundAttachments.size() != uniqueAttachmentIds.size()) {
            throw new ResourceNotFoundException(
                    ErrorCode.ATTACHMENT_NOT_FOUND, "One or more attachments were not found in this room");
        }

        Map<UUID, ChatAttachmentDocument> attachmentsById = foundAttachments.stream()
                .collect(Collectors.toMap(ChatAttachmentDocument::getId, Function.identity()));

        Instant now = Instant.now();
        Instant expirationCutoff = now.minus(PENDING_ATTACHMENT_TTL);
        List<ChatAttachmentDocument> orderedAttachments = new ArrayList<>(uniqueAttachmentIds.size());
        for (UUID attachmentId : uniqueAttachmentIds) {
            ChatAttachmentDocument chatAttachment = attachmentsById.get(attachmentId);
            if (chatAttachment == null) {
                throw new ResourceNotFoundException(
                        ErrorCode.ATTACHMENT_NOT_FOUND, "Chat attachment was not found in this room");
            }
            verifyAndMarkAttached(chatAttachment, callerAccountId, targetType, targetId, now, expirationCutoff);
            orderedAttachments.add(chatAttachment);
        }

        chatAttachmentRepository.saveAll(orderedAttachments);
        return orderedAttachments.stream().map(ChatAttachmentServiceImpl::toSummaryResponse).toList();
    }

    @Override
    public ChatAttachmentSummaryResponse attachGroupAvatar(UUID roomId, UUID callerAccountId, UUID attachmentId) {
        if (roomId == null || callerAccountId == null || attachmentId == null) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Group avatar attachmentId is required");
        }
        ChatAttachmentDocument chatAttachment = chatAttachmentRepository
                .findByIdAndRoomId(attachmentId, roomId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.ATTACHMENT_NOT_FOUND, "Group avatar attachment was not found in this group"));
        if (chatAttachment.getMediaKind() != ChatAttachmentMediaKind.IMAGE) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED,
                    "Group avatar attachment must be an allowed image type");
        }

        Instant now = Instant.now();
        verifyAndMarkAttached(
                chatAttachment,
                callerAccountId,
                ChatAttachmentTargetType.GROUP_AVATAR,
                roomId,
                now,
                now.minus(PENDING_ATTACHMENT_TTL));

        markDeletedByTarget(ChatAttachmentTargetType.GROUP_AVATAR, roomId);
        chatAttachmentRepository.save(chatAttachment);
        return toSummaryResponse(chatAttachment);
    }

    @Override
    public ChatAttachmentSummaryResponse attachRoomWallpaper(UUID roomId, UUID callerAccountId, UUID attachmentId) {
        if (roomId == null || callerAccountId == null || attachmentId == null) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Room wallpaper attachmentId is required");
        }
        ChatAttachmentDocument wallpaperAttachment = chatAttachmentRepository
                .findByIdAndRoomId(attachmentId, roomId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.ATTACHMENT_NOT_FOUND, "Room wallpaper attachment was not found in this room"));
        String normalizedContentType = wallpaperAttachment.getContentType() == null
                ? ""
                : wallpaperAttachment.getContentType().trim().toLowerCase(Locale.ROOT);
        if (wallpaperAttachment.getMediaKind() != ChatAttachmentMediaKind.IMAGE
                || !ALLOWED_WALLPAPER_CONTENT_TYPES.contains(normalizedContentType)) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED,
                    "Room wallpaper must be a JPG, PNG, or WebP image");
        }
        if (wallpaperAttachment.getSizeBytes() > MAX_WALLPAPER_SIZE_BYTES) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_SIZE_EXCEEDED,
                    "Room wallpaper image must not exceed 5 MB");
        }

        Instant now = Instant.now();
        verifyAndMarkAttached(
                wallpaperAttachment,
                callerAccountId,
                ChatAttachmentTargetType.ROOM_WALLPAPER,
                roomId,
                now,
                now.minus(PENDING_ATTACHMENT_TTL));

        markDeletedByTarget(ChatAttachmentTargetType.ROOM_WALLPAPER, roomId);
        chatAttachmentRepository.save(wallpaperAttachment);
        return toSummaryResponse(wallpaperAttachment);
    }

    @Override
    public Map<UUID, String> resolveAttachmentDownloadUrls(Collection<UUID> attachmentIds) {
        if (attachmentIds == null || attachmentIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> uniqueIds = attachmentIds.stream().filter(id -> id != null).distinct().toList();
        if (uniqueIds.isEmpty()) {
            return Map.of();
        }
        List<ChatAttachmentDocument> found = chatAttachmentRepository.findAllById(uniqueIds);
        if (found.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> urlsById = new LinkedHashMap<>();
        for (ChatAttachmentDocument attachment : found) {
            if (attachment.getStatus() != ChatAttachmentStatus.ATTACHED) {
                continue;
            }
            boolean inline = attachment.getMediaKind() == ChatAttachmentMediaKind.IMAGE;
            PresignedDownloadResult presigned = chatMediaStorage.createPresignedGetUrl(
                    attachment.getStorageKey(),
                    attachment.getOriginalFilename(),
                    attachment.getContentType(),
                    inline);
            if (presigned != null && presigned.downloadUrl() != null) {
                urlsById.put(attachment.getId(), presigned.downloadUrl());
            }
        }
        return urlsById;
    }

    private void verifyAndMarkAttached(
            ChatAttachmentDocument chatAttachment,
            UUID callerAccountId,
            ChatAttachmentTargetType targetType,
            UUID targetId,
            Instant now,
            Instant expirationCutoff) {
        if (!callerAccountId.equals(chatAttachment.getUploaderAccountId())
                || chatAttachment.getStatus() != ChatAttachmentStatus.PENDING
                || chatAttachment.getCreatedAt() == null
                || !chatAttachment.getCreatedAt().isAfter(expirationCutoff)) {
            throw new BusinessConflictException(
                    ErrorCode.ATTACHMENT_INVALID_STATE, "Attachment is expired, owned by another user, or already used");
        }

        if (targetType == ChatAttachmentTargetType.CHANNEL_POST_COMMENT
                && chatAttachment.getMediaKind() != ChatAttachmentMediaKind.IMAGE) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED,
                    "Only image attachments are allowed in channel post comments");
        }

        StoredObjectMetadata storedMetadata = chatMediaStorage
                .headObject(chatAttachment.getStorageKey())
                .orElseThrow(() -> new AppException(
                        ErrorCode.ATTACHMENT_UPLOAD_INCOMPLETE,
                        "Attachment file was not uploaded to storage"));

        long maxAllowedBytes = resolveMaxBytes(chatAttachment.getMediaKind());
        if (storedMetadata.contentLength() <= 0 || storedMetadata.contentLength() > maxAllowedBytes) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_SIZE_EXCEEDED,
                    "Uploaded attachment size exceeds allowed bounds");
        }
        validateUploadedObjectContent(chatAttachment, storedMetadata);

        chatAttachment.setStatus(ChatAttachmentStatus.ATTACHED);
        chatAttachment.setTargetType(targetType);
        chatAttachment.setTargetId(targetId);
        chatAttachment.setAttachedAt(now);
        chatAttachment.setSizeBytes(storedMetadata.contentLength());
    }

    @Override
    public void markDeletedByTarget(ChatAttachmentTargetType targetType, UUID targetId) {
        if (targetType == null || targetId == null) {
            return;
        }
        List<ChatAttachmentDocument> targetAttachments =
                chatAttachmentRepository.findByTargetTypeAndTargetIdIn(targetType, List.of(targetId));
        if (targetAttachments.isEmpty()) {
            return;
        }
        Instant deletedAt = Instant.now();
        for (ChatAttachmentDocument chatAttachment : targetAttachments) {
            if (chatAttachment.getStatus() != ChatAttachmentStatus.DELETED) {
                chatAttachment.setStatus(ChatAttachmentStatus.DELETED);
                chatAttachment.setDeletedAt(deletedAt);
            }
        }
        chatAttachmentRepository.saveAll(targetAttachments);
    }

    @Override
    public Map<UUID, List<ChatAttachmentSummaryResponse>> findSummariesByTargets(
            ChatAttachmentTargetType targetType, Collection<UUID> targetIds) {
        if (targetType == null || targetIds == null || targetIds.isEmpty()) {
            return Map.of();
        }
        List<ChatAttachmentDocument> attachedDocuments =
                chatAttachmentRepository.findByTargetTypeAndTargetIdIn(targetType, targetIds);
        if (attachedDocuments.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<ChatAttachmentSummaryResponse>> summariesByTargetId = new LinkedHashMap<>();
        for (ChatAttachmentDocument chatAttachment : attachedDocuments) {
            if (chatAttachment.getStatus() != ChatAttachmentStatus.ATTACHED || chatAttachment.getTargetId() == null) {
                continue;
            }
            summariesByTargetId
                    .computeIfAbsent(chatAttachment.getTargetId(), ignored -> new ArrayList<>())
                    .add(toSummaryResponse(chatAttachment));
        }
        return summariesByTargetId;
    }

    private void enforceMessageVisibilityIfApplicable(
            AuthorizedRoomContext roomContext,
            ChatAttachmentDocument chatAttachment,
            UUID callerAccountId) {
        if (chatAttachment.getTargetType() != ChatAttachmentTargetType.MESSAGE || chatAttachment.getTargetId() == null) {
            return;
        }
        ChatMessageDocument targetMessage = chatMessageRepository
                .findByIdAndRoomId(chatAttachment.getTargetId(), chatAttachment.getRoomId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        ErrorCode.ATTACHMENT_NOT_FOUND, "Target chat message was not found"));

        Long visibleFromSeq = roomContext.member() != null ? roomContext.member().getVisibleFromSeq() : null;
        if (!isMessageVisibleToCaller(targetMessage, visibleFromSeq, callerAccountId)) {
            throw new ResourceNotFoundException(
                    ErrorCode.ATTACHMENT_NOT_FOUND, "Chat attachment is not visible to the caller");
        }
    }

    private static boolean isMessageVisibleToCaller(
            ChatMessageDocument targetMessage, Long visibleFromSeq, UUID callerAccountId) {
        if (targetMessage == null) {
            return false;
        }
        if (targetMessage.isRevoked() || targetMessage.isHiddenFor(callerAccountId)) {
            return false;
        }
        return visibleFromSeq == null || visibleFromSeq <= 0 || targetMessage.getSeq() > visibleFromSeq;
    }

    private String resolveInlineImageUrlSafely(ChatAttachmentDocument chatAttachment) {
        if (chatAttachment.getMediaKind() != ChatAttachmentMediaKind.IMAGE) {
            return null;
        }
        try {
            PresignedDownloadResult presignedDownload = chatMediaStorage.createPresignedGetUrl(
                    chatAttachment.getStorageKey(),
                    chatAttachment.getOriginalFilename(),
                    chatAttachment.getContentType(),
                    true);
            return presignedDownload != null ? presignedDownload.downloadUrl() : null;
        } catch (RuntimeException ex) {
            log.warn("Failed to presign image attachment {} for room listing: {}",
                    chatAttachment.getId(), ex.getMessage());
            return null;
        }
    }

    private List<ChatAttachmentDocument> fetchCandidateRoomAttachments(
            UUID roomId,
            ChatAttachmentMediaKind mediaKind,
            Instant beforeAttachedAt,
            Pageable pageRequest) {
        if (beforeAttachedAt != null) {
            return mediaKind != null
                    ? chatAttachmentRepository
                            .findByRoomIdAndTargetTypeAndStatusAndMediaKindAndAttachedAtBeforeOrderByAttachedAtDesc(
                                    roomId,
                                    ChatAttachmentTargetType.MESSAGE,
                                    ChatAttachmentStatus.ATTACHED,
                                    mediaKind,
                                    beforeAttachedAt,
                                    pageRequest)
                    : chatAttachmentRepository
                            .findByRoomIdAndTargetTypeAndStatusAndAttachedAtBeforeOrderByAttachedAtDesc(
                                    roomId,
                                    ChatAttachmentTargetType.MESSAGE,
                                    ChatAttachmentStatus.ATTACHED,
                                    beforeAttachedAt,
                                    pageRequest);
        }
        return mediaKind != null
                ? chatAttachmentRepository.findByRoomIdAndTargetTypeAndStatusAndMediaKindOrderByAttachedAtDesc(
                        roomId,
                        ChatAttachmentTargetType.MESSAGE,
                        ChatAttachmentStatus.ATTACHED,
                        mediaKind,
                        pageRequest)
                : chatAttachmentRepository.findByRoomIdAndTargetTypeAndStatusOrderByAttachedAtDesc(
                        roomId,
                        ChatAttachmentTargetType.MESSAGE,
                        ChatAttachmentStatus.ATTACHED,
                        pageRequest);
    }

    private static int normalizeAttachmentLimit(Integer requestedLimit) {
        if (requestedLimit == null) {
            return DEFAULT_ROOM_ATTACHMENT_LIMIT;
        }
        return Math.max(1, Math.min(requestedLimit, MAX_ROOM_ATTACHMENT_LIMIT));
    }

    private static ChatAttachmentSummaryResponse toSummaryResponse(ChatAttachmentDocument chatAttachment) {
        return new ChatAttachmentSummaryResponse(
                chatAttachment.getId(),
                chatAttachment.getOriginalFilename(),
                chatAttachment.getContentType(),
                chatAttachment.getMediaKind(),
                chatAttachment.getSizeBytes());
    }

    private static String sanitizeOriginalFilename(String rawFilename) {
        if (rawFilename == null) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "originalFilename is required");
        }
        String sanitized = rawFilename.replaceAll("[\\r\\n\\u0000/\\\\]+", "_").trim();
        if (sanitized.isEmpty()) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "originalFilename must not be blank");
        }
        if (sanitized.length() > MAX_FILENAME_LENGTH) {
            return sanitized.substring(0, MAX_FILENAME_LENGTH);
        }
        return sanitized;
    }

    private static String normalizeMimeType(String rawContentType) {
        if (rawContentType == null || rawContentType.isBlank()) {
            throw new AppException(ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED, "contentType is required");
        }
        String baseType = rawContentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
        if (baseType.isEmpty()) {
            throw new AppException(ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED, "contentType is required");
        }
        return baseType;
    }

    private void validateUploadedObjectContent(
            ChatAttachmentDocument chatAttachment, StoredObjectMetadata storedMetadata) {
        if (storedMetadata.contentType() != null && !storedMetadata.contentType().isBlank()) {
            String storedBaseMime = normalizeMimeType(storedMetadata.contentType());
            if (!storedBaseMime.equals(chatAttachment.getContentType())) {
                chatMediaStorage.deleteObject(chatAttachment.getStorageKey());
                throw new AppException(
                        ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED,
                        "Uploaded attachment content type does not match declared type");
            }
        }

        byte[] headerBytes = chatMediaStorage
                .readObjectHeaderBytes(chatAttachment.getStorageKey(), MAGIC_HEADER_BYTES)
                .orElseThrow(() -> new AppException(
                        ErrorCode.ATTACHMENT_UPLOAD_INCOMPLETE,
                        "Attachment file was not uploaded to storage"));
        if (!matchesExpectedSignature(chatAttachment.getContentType(), headerBytes)) {
            chatMediaStorage.deleteObject(chatAttachment.getStorageKey());
            throw new AppException(
                    ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED,
                    "Uploaded file content does not match declared MIME type");
        }
    }

    private static void validateExtensionMatchesMime(
            String sanitizedFilename, String normalizedMimeType, MediaTypeRule mediaTypeRule) {
        String lowerFilename = sanitizedFilename.toLowerCase(Locale.ROOT);
        int lastDotIndex = lowerFilename.lastIndexOf('.');
        if (lastDotIndex <= 0 || lastDotIndex >= lowerFilename.length() - 1) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED,
                    "Attachment filename must include a valid extension for " + normalizedMimeType);
        }
        String fileExtension = lowerFilename.substring(lastDotIndex);
        if (!mediaTypeRule.allowedExtensions().contains(fileExtension)) {
            throw new AppException(
                    ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED,
                    "Attachment extension " + fileExtension + " does not match " + normalizedMimeType);
        }
    }

    private static boolean matchesExpectedSignature(String mimeType, byte[] headerBytes) {
        if (headerBytes == null || headerBytes.length == 0) {
            return false;
        }
        return switch (mimeType) {
            case "image/jpeg" -> startsWithBytes(headerBytes, 0xFF, 0xD8, 0xFF);
            case "image/png" -> startsWithBytes(headerBytes, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A);
            case "image/gif" -> startsWithAscii(headerBytes, 0, "GIF87a")
                    || startsWithAscii(headerBytes, 0, "GIF89a");
            case "image/webp" -> startsWithAscii(headerBytes, 0, "RIFF")
                    && startsWithAscii(headerBytes, 8, "WEBP");
            case "application/pdf" -> startsWithAscii(headerBytes, 0, "%PDF-");
            case "application/zip",
                    "application/x-zip-compressed",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation" ->
                    startsWithBytes(headerBytes, 0x50, 0x4B, 0x03, 0x04)
                            || startsWithBytes(headerBytes, 0x50, 0x4B, 0x05, 0x06)
                            || startsWithBytes(headerBytes, 0x50, 0x4B, 0x07, 0x08);
            case "application/msword",
                    "application/vnd.ms-excel",
                    "application/vnd.ms-powerpoint" ->
                    startsWithBytes(headerBytes, 0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1);
            case "text/plain", "text/csv" -> true;
            default -> false;
        };
    }

    private static boolean startsWithBytes(byte[] content, int... signature) {
        if (content.length < signature.length) {
            return false;
        }
        for (int index = 0; index < signature.length; index++) {
            if ((content[index] & 0xFF) != signature[index]) {
                return false;
            }
        }
        return true;
    }

    private static boolean startsWithAscii(byte[] content, int offset, String signature) {
        byte[] expectedBytes = signature.getBytes(StandardCharsets.US_ASCII);
        if (content.length < offset + expectedBytes.length) {
            return false;
        }
        for (int index = 0; index < expectedBytes.length; index++) {
            if (content[offset + index] != expectedBytes[index]) {
                return false;
            }
        }
        return true;
    }

    private static void validateNotBlockedExtension(String filename) {
        String lowerName = filename.toLowerCase(Locale.ROOT);
        for (String blockedExtension : BLOCKED_EXTENSIONS) {
            if (lowerName.endsWith(blockedExtension)) {
                throw new AppException(
                        ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED,
                        "Blocked attachment file extension: " + blockedExtension);
            }
        }
    }

    private long resolveMaxBytes(ChatAttachmentMediaKind mediaKind) {
        Long configuredLimit = mediaKind == ChatAttachmentMediaKind.IMAGE
                ? chatAttachmentProperties.getMaxImageBytes()
                : chatAttachmentProperties.getMaxDocumentBytes();
        String propertyKey = mediaKind == ChatAttachmentMediaKind.IMAGE
                ? "app.chat.attachment.max-image-bytes"
                : "app.chat.attachment.max-document-bytes";
        if (configuredLimit == null || configuredLimit <= 0) {
            throw new IllegalStateException("Missing or invalid configuration property: " + propertyKey);
        }
        return configuredLimit;
    }

    private int resolveMaxCount(ChatAttachmentTargetType targetType) {
        if (targetType == ChatAttachmentTargetType.CHANNEL_POST_COMMENT) {
            return 1;
        }
        Integer configuredLimit = targetType == ChatAttachmentTargetType.CHANNEL_POST
                ? chatAttachmentProperties.getMaxChannelPostAttachments()
                : chatAttachmentProperties.getMaxMessageAttachments();
        String propertyKey = targetType == ChatAttachmentTargetType.CHANNEL_POST
                ? "app.chat.attachment.max-channel-post-attachments"
                : "app.chat.attachment.max-message-attachments";
        if (configuredLimit == null || configuredLimit <= 0) {
            throw new IllegalStateException("Missing or invalid configuration property: " + propertyKey);
        }
        return configuredLimit;
    }

    private AuthorizedRoomContext requireWritableAttachmentRoom(UUID roomId, UUID callerAccountId) {
        AuthorizedRoomContext readContext = chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId);
        ChatRoomDocument room = readContext.room();
        if (room.getRoomType() == ChatRoomType.CHANNEL) {
            return room.getProjectId() != null
                    ? chatAccessPolicy.requireChannelMember(room.getProjectId(), roomId, callerAccountId, true)
                    : chatAccessPolicy.requireGlobalChannelMember(roomId, callerAccountId, true);
        }
        return chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId);
    }

    private static String buildStorageKey(UUID roomId, UUID attachmentId, String extension, Instant now) {
        ZonedDateTime utcTime = now.atZone(ZoneOffset.UTC);
        return String.format(
                "chat/%s/%04d/%02d/%s.%s",
                roomId, utcTime.getYear(), utcTime.getMonthValue(), attachmentId, extension);
    }
}
