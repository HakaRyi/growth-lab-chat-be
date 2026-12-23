package com.go.go.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.go.go.chat.contract.ChatAttachmentSummaryResponse;
import com.go.go.chat.dto.AttachmentPresignRequest;
import com.go.go.chat.dto.AttachmentPresignResponse;
import com.go.go.chat.dto.AttachmentUrlResponse;
import com.go.go.chat.dto.ChatRoomAttachmentItemResponse;
import com.go.go.chat.entities.ChatAttachmentDocument;
import com.go.go.chat.entities.ChatMessageDocument;
import com.go.go.chat.entities.ChatRoomDocument;
import com.go.go.chat.entities.ChatRoomMemberDocument;
import com.go.go.chat.enums.ChatAttachmentMediaKind;
import com.go.go.chat.enums.ChatAttachmentStatus;
import com.go.go.chat.enums.ChatAttachmentTargetType;
import com.go.go.chat.enums.ChatMemberStatus;
import com.go.go.chat.enums.ChatRoomRole;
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
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ChatAttachmentServiceImplTest {

    @Mock
    private ChatAccessPolicy chatAccessPolicy;

    @Mock
    private ChatAttachmentRepository chatAttachmentRepository;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private ChatMediaStorage chatMediaStorage;

    private ChatAttachmentProperties attachmentProperties;
    private ChatAttachmentServiceImpl attachmentService;
    private ChatAttachmentCleanupJob cleanupJob;

    private UUID roomId;
    private UUID callerAccountId;
    private AuthorizedRoomContext dmRoomContext;

    @BeforeEach
    void setUp() {
        attachmentProperties = new ChatAttachmentProperties();
        attachmentProperties.setMaxImageBytes(10L * 1024L * 1024L);
        attachmentProperties.setMaxDocumentBytes(25L * 1024L * 1024L);
        attachmentProperties.setMaxMessageAttachments(5);
        attachmentProperties.setMaxChannelPostAttachments(10);

        attachmentService = new ChatAttachmentServiceImpl(
                chatAccessPolicy,
                chatAttachmentRepository,
                chatMessageRepository,
                chatMediaStorage,
                attachmentProperties);
        cleanupJob = new ChatAttachmentCleanupJob(chatAttachmentRepository, chatMediaStorage);

        roomId = UUID.randomUUID();
        callerAccountId = UUID.randomUUID();

        ChatRoomDocument chatRoom = new ChatRoomDocument();
        chatRoom.setId(roomId);
        chatRoom.setRoomType(ChatRoomType.DM);

        ChatRoomMemberDocument membership = new ChatRoomMemberDocument();
        membership.setRoomId(roomId);
        membership.setAccountId(callerAccountId);
        membership.setRoomRole(ChatRoomRole.MEMBER);
        membership.setStatus(ChatMemberStatus.ACTIVE);

        dmRoomContext = new AuthorizedRoomContext(chatRoom, membership, null);
        lenient().when(chatAccessPolicy.requireCanSendMessage(roomId, callerAccountId)).thenReturn(dmRoomContext);
        lenient().when(chatAccessPolicy.requireRoomReadAccess(roomId, callerAccountId)).thenReturn(dmRoomContext);
    }

    @Test
    void presignUpload_acceptsValidImageAndPersistsPendingDocument() {
        Instant expiresAt = Instant.now().plusSeconds(300);
        when(chatMediaStorage.createPresignedPutUrl(any(), eq("image/webp"), eq(120_000L)))
                .thenReturn(new PresignedUploadResult("https://s3.example.test/put-url", expiresAt));
        when(chatAttachmentRepository.save(any(ChatAttachmentDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttachmentPresignResponse presignResponse = attachmentService.presignUpload(
                roomId,
                callerAccountId,
                new AttachmentPresignRequest("photo.webp", "image/webp", 120_000L));

        assertThat(presignResponse.uploadUrl()).isEqualTo("https://s3.example.test/put-url");
        assertThat(presignResponse.storageKey()).startsWith("chat/" + roomId + "/");
        assertThat(presignResponse.storageKey()).endsWith(".webp");
        assertThat(presignResponse.expiresAt()).isEqualTo(expiresAt);
    }

    @Test
    void presignUpload_rejectsSvgHtmlAndExecutableTypes() {
        assertThatThrownBy(() -> attachmentService.presignUpload(
                        roomId,
                        callerAccountId,
                        new AttachmentPresignRequest("vector.svg", "image/svg+xml", 1024L)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED);

        assertThatThrownBy(() -> attachmentService.presignUpload(
                        roomId,
                        callerAccountId,
                        new AttachmentPresignRequest("script.exe", "application/pdf", 1024L)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED);
    }

    @Test
    void presignUpload_rejectsOversizedImage() {
        long oversizedImageBytes = attachmentProperties.getMaxImageBytes() + 1L;
        assertThatThrownBy(() -> attachmentService.presignUpload(
                        roomId,
                        callerAccountId,
                        new AttachmentPresignRequest("huge.png", "image/png", oversizedImageBytes)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_SIZE_EXCEEDED);
    }

    @Test
    void presignUpload_rejectsMismatchedOrMissingExtension() {
        assertThatThrownBy(() -> attachmentService.presignUpload(
                        roomId,
                        callerAccountId,
                        new AttachmentPresignRequest("photo.pdf", "image/jpeg", 2_048L)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED);

        assertThatThrownBy(() -> attachmentService.presignUpload(
                        roomId,
                        callerAccountId,
                        new AttachmentPresignRequest("noextension", "image/png", 2_048L)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED);
    }

    @Test
    void presignUpload_acceptsValidAlternativeExtension() {
        Instant expiresAt = Instant.now().plusSeconds(300);
        when(chatMediaStorage.createPresignedPutUrl(any(), eq("image/jpeg"), eq(45_000L)))
                .thenReturn(new PresignedUploadResult("https://s3.example.test/put-jpg", expiresAt));
        when(chatAttachmentRepository.save(any(ChatAttachmentDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AttachmentPresignResponse presignResponse = attachmentService.presignUpload(
                roomId,
                callerAccountId,
                new AttachmentPresignRequest("photo.JPEG", "image/jpeg", 45_000L));

        assertThat(presignResponse.storageKey()).endsWith(".jpg");
        assertThat(presignResponse.uploadUrl()).isEqualTo("https://s3.example.test/put-jpg");
    }

    @Test
    void attachmentLimits_respectConfiguredProperties() {
        attachmentProperties.setMaxImageBytes(1024L);
        attachmentProperties.setMaxMessageAttachments(2);

        assertThatThrownBy(() -> attachmentService.presignUpload(
                        roomId,
                        callerAccountId,
                        new AttachmentPresignRequest("photo.png", "image/png", 1025L)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_SIZE_EXCEEDED);

        List<UUID> threeAttachmentIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        assertThatThrownBy(() -> attachmentService.attachToTarget(
                        roomId,
                        callerAccountId,
                        ChatAttachmentTargetType.MESSAGE,
                        UUID.randomUUID(),
                        threeAttachmentIds))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_SIZE_EXCEEDED);
    }

    @Test
    void attachToTarget_rejectsWhenFileMissingOnS3() {
        UUID attachmentId = UUID.randomUUID();
        ChatAttachmentDocument pendingAttachment = createPendingAttachment(attachmentId, 50_000L);
        when(chatAttachmentRepository.findByRoomIdAndIdIn(roomId, List.of(attachmentId)))
                .thenReturn(List.of(pendingAttachment));
        when(chatMediaStorage.headObject(pendingAttachment.getStorageKey())).thenReturn(Optional.empty());

        UUID messageId = UUID.randomUUID();
        assertThatThrownBy(() -> attachmentService.attachToTarget(
                        roomId,
                        callerAccountId,
                        ChatAttachmentTargetType.MESSAGE,
                        messageId,
                        List.of(attachmentId)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_UPLOAD_INCOMPLETE);
    }

    @Test
    void attachToTarget_rejectsMoreThanFiveAttachmentsForMessage() {
        List<UUID> sixAttachmentIds = List.of(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID());

        assertThatThrownBy(() -> attachmentService.attachToTarget(
                        roomId,
                        callerAccountId,
                        ChatAttachmentTargetType.MESSAGE,
                        UUID.randomUUID(),
                        sixAttachmentIds))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_SIZE_EXCEEDED);
    }

    @Test
    void attachToTarget_marksAttachedAndUsesVerifiedS3ContentLength() {
        UUID attachmentId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        ChatAttachmentDocument pendingAttachment = createPendingAttachment(attachmentId, 50_000L);
        when(chatAttachmentRepository.findByRoomIdAndIdIn(roomId, List.of(attachmentId)))
                .thenReturn(List.of(pendingAttachment));
        when(chatMediaStorage.headObject(pendingAttachment.getStorageKey()))
                .thenReturn(Optional.of(new StoredObjectMetadata(48_500L, "image/webp")));
        when(chatMediaStorage.readObjectHeaderBytes(pendingAttachment.getStorageKey(), 16))
                .thenReturn(Optional.of(validWebpHeader()));
        when(chatAttachmentRepository.saveAll(any())).thenAnswer(invocation -> invocation.getArgument(0));

        List<ChatAttachmentSummaryResponse> summaries = attachmentService.attachToTarget(
                roomId, callerAccountId, ChatAttachmentTargetType.MESSAGE, messageId, List.of(attachmentId));

        assertThat(summaries).hasSize(1);
        assertThat(summaries.getFirst().sizeBytes()).isEqualTo(48_500L);
        assertThat(pendingAttachment.getStatus()).isEqualTo(ChatAttachmentStatus.ATTACHED);
        assertThat(pendingAttachment.getTargetId()).isEqualTo(messageId);
    }

    @Test
    void attachToTarget_rejectsSpoofedMagicBytesAndDeletesObject() {
        UUID attachmentId = UUID.randomUUID();
        ChatAttachmentDocument pendingAttachment = createPendingAttachment(attachmentId, 20_000L);
        when(chatAttachmentRepository.findByRoomIdAndIdIn(roomId, List.of(attachmentId)))
                .thenReturn(List.of(pendingAttachment));
        when(chatMediaStorage.headObject(pendingAttachment.getStorageKey()))
                .thenReturn(Optional.of(new StoredObjectMetadata(20_000L, "image/webp")));
        when(chatMediaStorage.readObjectHeaderBytes(pendingAttachment.getStorageKey(), 16))
                .thenReturn(Optional.of("not-a-real-webp!".getBytes(StandardCharsets.UTF_8)));

        UUID messageId = UUID.randomUUID();
        assertThatThrownBy(() -> attachmentService.attachToTarget(
                        roomId,
                        callerAccountId,
                        ChatAttachmentTargetType.MESSAGE,
                        messageId,
                        List.of(attachmentId)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED);
        verify(chatMediaStorage).deleteObject(pendingAttachment.getStorageKey());
    }

    @Test
    void attachToTarget_rejectsMismatchedS3ContentTypeAndDeletesObject() {
        UUID attachmentId = UUID.randomUUID();
        ChatAttachmentDocument pendingAttachment = createPendingAttachment(attachmentId, 20_000L);
        when(chatAttachmentRepository.findByRoomIdAndIdIn(roomId, List.of(attachmentId)))
                .thenReturn(List.of(pendingAttachment));
        when(chatMediaStorage.headObject(pendingAttachment.getStorageKey()))
                .thenReturn(Optional.of(new StoredObjectMetadata(20_000L, "application/octet-stream")));

        UUID messageId = UUID.randomUUID();
        assertThatThrownBy(() -> attachmentService.attachToTarget(
                        roomId,
                        callerAccountId,
                        ChatAttachmentTargetType.MESSAGE,
                        messageId,
                        List.of(attachmentId)))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED);
        verify(chatMediaStorage).deleteObject(pendingAttachment.getStorageKey());
    }

    @Test
    void createDownloadUrl_blocksDeletedAttachmentAndRespectsVisibleFromSeq() {
        UUID attachmentId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        ChatAttachmentDocument deletedAttachment = createPendingAttachment(attachmentId, 12_000L);
        deletedAttachment.setStatus(ChatAttachmentStatus.DELETED);
        when(chatAttachmentRepository.findByIdAndRoomId(attachmentId, roomId))
                .thenReturn(Optional.of(deletedAttachment));

        assertThatThrownBy(() -> attachmentService.createDownloadUrl(roomId, attachmentId, callerAccountId))
                .isInstanceOf(ResourceNotFoundException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_NOT_FOUND);

        ChatAttachmentDocument attachedAttachment = createPendingAttachment(attachmentId, 12_000L);
        attachedAttachment.setStatus(ChatAttachmentStatus.ATTACHED);
        attachedAttachment.setTargetType(ChatAttachmentTargetType.MESSAGE);
        attachedAttachment.setTargetId(messageId);

        dmRoomContext.member().setVisibleFromSeq(10L);
        ChatMessageDocument hiddenHistoryMessage = new ChatMessageDocument();
        hiddenHistoryMessage.setId(messageId);
        hiddenHistoryMessage.setRoomId(roomId);
        hiddenHistoryMessage.setSeq(10L);

        when(chatAttachmentRepository.findByIdAndRoomId(attachmentId, roomId))
                .thenReturn(Optional.of(attachedAttachment));
        when(chatMessageRepository.findByIdAndRoomId(messageId, roomId))
                .thenReturn(Optional.of(hiddenHistoryMessage));

        assertThatThrownBy(() -> attachmentService.createDownloadUrl(roomId, attachmentId, callerAccountId))
                .isInstanceOf(ResourceNotFoundException.class);

        hiddenHistoryMessage.setSeq(11L);
        Instant downloadExpiry = Instant.now().plusSeconds(900);
        when(chatMediaStorage.createPresignedGetUrl(
                        attachedAttachment.getStorageKey(), "photo.webp", "image/webp", true))
                .thenReturn(new PresignedDownloadResult("https://s3.example.test/get-url", downloadExpiry));

        AttachmentUrlResponse urlResponse =
                attachmentService.createDownloadUrl(roomId, attachmentId, callerAccountId);
        assertThat(urlResponse.downloadUrl()).isEqualTo("https://s3.example.test/get-url");
    }

    @Test
    void markDeletedByTarget_andFindSummariesByTargets_filterOutDeletedAttachments() {
        UUID messageId = UUID.randomUUID();
        ChatAttachmentDocument attached = createPendingAttachment(UUID.randomUUID(), 20_000L);
        attached.setStatus(ChatAttachmentStatus.ATTACHED);
        attached.setTargetType(ChatAttachmentTargetType.MESSAGE);
        attached.setTargetId(messageId);

        when(chatAttachmentRepository.findByTargetTypeAndTargetIdIn(
                        ChatAttachmentTargetType.MESSAGE, List.of(messageId)))
                .thenReturn(List.of(attached));

        Map<UUID, List<ChatAttachmentSummaryResponse>> beforeRevoke = attachmentService.findSummariesByTargets(
                ChatAttachmentTargetType.MESSAGE, List.of(messageId));
        assertThat(beforeRevoke.get(messageId)).hasSize(1);

        attachmentService.markDeletedByTarget(ChatAttachmentTargetType.MESSAGE, messageId);
        assertThat(attached.getStatus()).isEqualTo(ChatAttachmentStatus.DELETED);

        Map<UUID, List<ChatAttachmentSummaryResponse>> afterRevoke = attachmentService.findSummariesByTargets(
                ChatAttachmentTargetType.MESSAGE, List.of(messageId));
        assertThat(afterRevoke).isEmpty();
    }

    @Test
    void deletePendingAttachment_rejectsOtherUsersOrAttachedFiles() {
        UUID attachmentId = UUID.randomUUID();
        ChatAttachmentDocument otherUsersAttachment = createPendingAttachment(attachmentId, 5_000L);
        otherUsersAttachment.setUploaderAccountId(UUID.randomUUID());
        when(chatAttachmentRepository.findByIdAndRoomId(attachmentId, roomId))
                .thenReturn(Optional.of(otherUsersAttachment));

        assertThatThrownBy(() -> attachmentService.deletePendingAttachment(roomId, attachmentId, callerAccountId))
                .isInstanceOf(BusinessConflictException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_INVALID_STATE);
        verify(chatMediaStorage, never()).deleteObject(any());
    }

    @Test
    void cleanupJob_deletesExpiredPendingAttachmentsFromS3AndMongo() {
        ChatAttachmentDocument expiredAttachment = createPendingAttachment(UUID.randomUUID(), 5_000L);
        when(chatAttachmentRepository.findByStatusAndCreatedAtBefore(eq(ChatAttachmentStatus.PENDING), any()))
                .thenReturn(List.of(expiredAttachment));

        cleanupJob.cleanupExpiredPendingAttachments();

        verify(chatMediaStorage).deleteObject(expiredAttachment.getStorageKey());
        verify(chatAttachmentRepository).delete(expiredAttachment);
    }

    @Test
    void attachGroupAvatar_rejectsDocumentReplacesOldAvatarAndResolvesDownloadUrl() {
        UUID docAttachmentId = UUID.randomUUID();
        ChatAttachmentDocument docAttachment = createPendingAttachment(docAttachmentId, 2_048L);
        docAttachment.setMediaKind(ChatAttachmentMediaKind.DOCUMENT);
        docAttachment.setContentType("application/pdf");
        docAttachment.setOriginalFilename("doc.pdf");
        when(chatAttachmentRepository.findByIdAndRoomId(docAttachmentId, roomId))
                .thenReturn(Optional.of(docAttachment));

        assertThatThrownBy(() -> attachmentService.attachGroupAvatar(roomId, callerAccountId, docAttachmentId))
                .isInstanceOf(AppException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ATTACHMENT_TYPE_NOT_ALLOWED);

        UUID oldAvatarId = UUID.randomUUID();
        ChatAttachmentDocument oldAvatar = createPendingAttachment(oldAvatarId, 3_000L);
        oldAvatar.setStatus(ChatAttachmentStatus.ATTACHED);
        oldAvatar.setTargetType(ChatAttachmentTargetType.GROUP_AVATAR);
        oldAvatar.setTargetId(roomId);

        UUID newAvatarId = UUID.randomUUID();
        ChatAttachmentDocument newAvatar = createPendingAttachment(newAvatarId, 4_096L);
        when(chatAttachmentRepository.findByIdAndRoomId(newAvatarId, roomId))
                .thenReturn(Optional.of(newAvatar));
        when(chatMediaStorage.headObject(newAvatar.getStorageKey()))
                .thenReturn(Optional.of(new StoredObjectMetadata(4_096L, "image/webp")));
        when(chatMediaStorage.readObjectHeaderBytes(newAvatar.getStorageKey(), 16))
                .thenReturn(Optional.of(validWebpHeader()));
        when(chatAttachmentRepository.findByTargetTypeAndTargetIdIn(
                        ChatAttachmentTargetType.GROUP_AVATAR, List.of(roomId)))
                .thenReturn(List.of(oldAvatar));

        ChatAttachmentSummaryResponse summary =
                attachmentService.attachGroupAvatar(roomId, callerAccountId, newAvatarId);

        assertThat(summary.attachmentId()).isEqualTo(newAvatarId);
        assertThat(oldAvatar.getStatus()).isEqualTo(ChatAttachmentStatus.DELETED);
        assertThat(newAvatar.getStatus()).isEqualTo(ChatAttachmentStatus.ATTACHED);
        assertThat(newAvatar.getTargetType()).isEqualTo(ChatAttachmentTargetType.GROUP_AVATAR);
        assertThat(newAvatar.getTargetId()).isEqualTo(roomId);

        when(chatAttachmentRepository.findAllById(List.of(newAvatarId))).thenReturn(List.of(newAvatar));
        when(chatMediaStorage.createPresignedGetUrl(
                        newAvatar.getStorageKey(), newAvatar.getOriginalFilename(), newAvatar.getContentType(), true))
                .thenReturn(new PresignedDownloadResult("https://s3.local/avatar.webp", Instant.now().plusSeconds(300)));

        Map<UUID, String> urls = attachmentService.resolveAttachmentDownloadUrls(List.of(newAvatarId));
        assertThat(urls).containsEntry(newAvatarId, "https://s3.local/avatar.webp");
    }

    @Test
    void listRoomAttachments_filtersRevokedHiddenAndPreJoinMessagesAndSignsImages() {
        dmRoomContext.member().setVisibleFromSeq(5L);

        UUID visibleImageId = UUID.randomUUID();
        UUID visibleImageMessageId = UUID.randomUUID();
        ChatAttachmentDocument visibleImage = createPendingAttachment(visibleImageId, 4_096L);
        visibleImage.setStatus(ChatAttachmentStatus.ATTACHED);
        visibleImage.setTargetType(ChatAttachmentTargetType.MESSAGE);
        visibleImage.setTargetId(visibleImageMessageId);
        visibleImage.setAttachedAt(Instant.now().minusSeconds(10));

        UUID revokedImageId = UUID.randomUUID();
        UUID revokedMessageId = UUID.randomUUID();
        ChatAttachmentDocument revokedImage = createPendingAttachment(revokedImageId, 2_048L);
        revokedImage.setStatus(ChatAttachmentStatus.ATTACHED);
        revokedImage.setTargetType(ChatAttachmentTargetType.MESSAGE);
        revokedImage.setTargetId(revokedMessageId);
        revokedImage.setAttachedAt(Instant.now().minusSeconds(20));

        UUID hiddenDocId = UUID.randomUUID();
        UUID hiddenMessageId = UUID.randomUUID();
        ChatAttachmentDocument hiddenDoc = createPendingAttachment(hiddenDocId, 1_024L);
        hiddenDoc.setMediaKind(ChatAttachmentMediaKind.DOCUMENT);
        hiddenDoc.setOriginalFilename("secret.pdf");
        hiddenDoc.setContentType("application/pdf");
        hiddenDoc.setStatus(ChatAttachmentStatus.ATTACHED);
        hiddenDoc.setTargetType(ChatAttachmentTargetType.MESSAGE);
        hiddenDoc.setTargetId(hiddenMessageId);
        hiddenDoc.setAttachedAt(Instant.now().minusSeconds(30));

        UUID preJoinImageId = UUID.randomUUID();
        UUID preJoinMessageId = UUID.randomUUID();
        ChatAttachmentDocument preJoinImage = createPendingAttachment(preJoinImageId, 1_500L);
        preJoinImage.setStatus(ChatAttachmentStatus.ATTACHED);
        preJoinImage.setTargetType(ChatAttachmentTargetType.MESSAGE);
        preJoinImage.setTargetId(preJoinMessageId);
        preJoinImage.setAttachedAt(Instant.now().minusSeconds(40));

        ChatMessageDocument visibleMessage = new ChatMessageDocument();
        visibleMessage.setId(visibleImageMessageId);
        visibleMessage.setRoomId(roomId);
        visibleMessage.setSenderAccountId(callerAccountId);
        visibleMessage.setSeq(12L);

        ChatMessageDocument revokedMessage = new ChatMessageDocument();
        revokedMessage.setId(revokedMessageId);
        revokedMessage.setRoomId(roomId);
        revokedMessage.setSeq(11L);
        revokedMessage.setRevokedAt(Instant.now());

        ChatMessageDocument hiddenMessage = new ChatMessageDocument();
        hiddenMessage.setId(hiddenMessageId);
        hiddenMessage.setRoomId(roomId);
        hiddenMessage.setSeq(10L);
        hiddenMessage.setHiddenByAccountIds(java.util.Set.of(callerAccountId));

        ChatMessageDocument preJoinMessage = new ChatMessageDocument();
        preJoinMessage.setId(preJoinMessageId);
        preJoinMessage.setRoomId(roomId);
        preJoinMessage.setSeq(5L);

        when(chatAttachmentRepository.findByRoomIdAndTargetTypeAndStatusAndMediaKindOrderByAttachedAtDesc(
                        eq(roomId),
                        eq(ChatAttachmentTargetType.MESSAGE),
                        eq(ChatAttachmentStatus.ATTACHED),
                        eq(ChatAttachmentMediaKind.IMAGE),
                        any()))
                .thenReturn(List.of(visibleImage, revokedImage, preJoinImage));
        when(chatMessageRepository.findAllById(any()))
                .thenReturn(List.of(visibleMessage, revokedMessage, preJoinMessage));
        when(chatMediaStorage.createPresignedGetUrl(
                        visibleImage.getStorageKey(),
                        visibleImage.getOriginalFilename(),
                        visibleImage.getContentType(),
                        true))
                .thenReturn(new PresignedDownloadResult("https://s3.local/visible.webp", Instant.now().plusSeconds(300)));

        List<ChatRoomAttachmentItemResponse> imageItems = attachmentService.listRoomAttachments(
                roomId, callerAccountId, ChatAttachmentMediaKind.IMAGE, 20);

        assertThat(imageItems).hasSize(1);
        assertThat(imageItems.get(0).attachmentId()).isEqualTo(visibleImageId);
        assertThat(imageItems.get(0).messageSeq()).isEqualTo(12L);
        assertThat(imageItems.get(0).downloadUrl()).isEqualTo("https://s3.local/visible.webp");

        when(chatAttachmentRepository.findByRoomIdAndTargetTypeAndStatusAndMediaKindOrderByAttachedAtDesc(
                        eq(roomId),
                        eq(ChatAttachmentTargetType.MESSAGE),
                        eq(ChatAttachmentStatus.ATTACHED),
                        eq(ChatAttachmentMediaKind.DOCUMENT),
                        any()))
                .thenReturn(List.of(hiddenDoc));
        when(chatMessageRepository.findAllById(any())).thenReturn(List.of(hiddenMessage));

        List<ChatRoomAttachmentItemResponse> documentItems = attachmentService.listRoomAttachments(
                roomId, callerAccountId, ChatAttachmentMediaKind.DOCUMENT, 20);
        assertThat(documentItems).isEmpty();

        Instant cursorBefore = Instant.now().minusSeconds(5);
        when(chatAttachmentRepository.findByRoomIdAndTargetTypeAndStatusAndMediaKindAndAttachedAtBeforeOrderByAttachedAtDesc(
                        eq(roomId),
                        eq(ChatAttachmentTargetType.MESSAGE),
                        eq(ChatAttachmentStatus.ATTACHED),
                        eq(ChatAttachmentMediaKind.IMAGE),
                        eq(cursorBefore),
                        any()))
                .thenReturn(List.of(visibleImage));
        when(chatMessageRepository.findAllById(any())).thenReturn(List.of(visibleMessage));

        List<ChatRoomAttachmentItemResponse> pagedImageItems = attachmentService.listRoomAttachments(
                roomId, callerAccountId, ChatAttachmentMediaKind.IMAGE, 20, cursorBefore);
        assertThat(pagedImageItems).hasSize(1);
        assertThat(pagedImageItems.get(0).attachmentId()).isEqualTo(visibleImageId);
    }

    private ChatAttachmentDocument createPendingAttachment(UUID attachmentId, long sizeBytes) {
        ChatAttachmentDocument chatAttachment = new ChatAttachmentDocument();
        chatAttachment.setId(attachmentId);
        chatAttachment.setRoomId(roomId);
        chatAttachment.setUploaderAccountId(callerAccountId);
        chatAttachment.setStorageKey("chat/" + roomId + "/2026/12/" + attachmentId + ".webp");
        chatAttachment.setOriginalFilename("photo.webp");
        chatAttachment.setContentType("image/webp");
        chatAttachment.setMediaKind(ChatAttachmentMediaKind.IMAGE);
        chatAttachment.setSizeBytes(sizeBytes);
        chatAttachment.setStatus(ChatAttachmentStatus.PENDING);
        chatAttachment.setCreatedAt(Instant.now().minusSeconds(60));
        return chatAttachment;
    }

    private static byte[] validWebpHeader() {
        return "RIFF\u0018\u0000\u0000\u0000WEBP\u0000\u0000\u0000\u0000".getBytes(StandardCharsets.ISO_8859_1);
    }
}
