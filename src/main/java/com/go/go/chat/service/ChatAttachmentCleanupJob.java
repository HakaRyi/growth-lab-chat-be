package com.go.go.chat.service;

import com.go.go.chat.entities.ChatAttachmentDocument;
import com.go.go.chat.enums.ChatAttachmentStatus;
import com.go.go.chat.repository.ChatAttachmentRepository;
import com.go.go.chat.storage.ChatMediaStorage;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Periodically removes expired PENDING attachments from S3 and MongoDB after 24 hours. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnBean(ChatMediaStorage.class)
public class ChatAttachmentCleanupJob {

    private final ChatAttachmentRepository chatAttachmentRepository;
    private final ChatMediaStorage chatMediaStorage;

    @Scheduled(fixedDelayString = "${app.chat.attachments.cleanup-interval-ms:3600000}")
    public void cleanupExpiredPendingAttachments() {
        Instant cutoff = Instant.now().minus(ChatAttachmentServiceImpl.PENDING_ATTACHMENT_TTL);
        List<ChatAttachmentDocument> expiredAttachments =
                chatAttachmentRepository.findByStatusAndCreatedAtBefore(ChatAttachmentStatus.PENDING, cutoff);
        for (ChatAttachmentDocument expiredAttachment : expiredAttachments) {
            try {
                chatMediaStorage.deleteObject(expiredAttachment.getStorageKey());
                chatAttachmentRepository.delete(expiredAttachment);
            } catch (RuntimeException ex) {
                log.warn(
                        "Failed to clean up expired pending attachmentId={}, storageKey={}",
                        expiredAttachment.getId(),
                        expiredAttachment.getStorageKey(),
                        ex);
            }
        }
    }
}
